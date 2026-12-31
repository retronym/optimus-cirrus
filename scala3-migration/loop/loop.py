"""loop.py CONFIG status | run [--max N] | check MODULE STAGE | retry MODULE STAGE

Takes modules through the stages of a migration. This program picks the work and judges it; a worker, normally an agent,
only edits. ../LOOP.md says why it is split this way, and obt.json is an example of CONFIG.

  status   what is done, in review, ready, waiting or escalated
  run      hand out all ready work until none is left. A unit of work is one stage of one module, in a git worktree of its own
  check    run the gates of a stage, and of those before it, in the current checkout. Records nothing
  retry    forget an escalation, after a person has dealt with its cause

$LOOP_STATE is a directory for state, logs and worktrees. Deleting it loses no work that was merged: gates run before any
worker does, so finished modules are found to be finished."""
import collections, concurrent.futures as cf, hashlib, json, os, re, subprocess, sys, threading
sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))

class Loop:
    def __init__(self, config):
        self.c = json.load(open(config)); self.dir = os.path.abspath(os.environ["LOOP_STATE"]); self.lock = threading.RLock(); self.trees = {}
        self.stages = [s["name"] for s in self.c["stages"]]; self.repo = self.git("rev-parse", "--show-toplevel", cwd=os.path.dirname(os.path.abspath(config)))
        self.base = os.environ.get("LOOP_BASE") or self.c["base"]
        os.makedirs(self.dir + "/state", exist_ok=True)

    def git(self, *a, cwd=None, check=True):
        r = subprocess.run(["git", *a], cwd=cwd or self.repo, capture_output=True, text=True)
        if check and r.returncode: raise RuntimeError(f"git {' '.join(a)}: {r.stderr.strip()}")
        return r.stdout.strip()

    # What a result is about: the sources of the module, and the gates and options that judged them.
    def tree(self, m, commit):
        if (m, commit) not in self.trees:
            paths = self.c["modules"][m]["paths"] + self.c.get("gate_paths", [])
            self.trees[m, commit] = hashlib.sha1((self.git("ls-tree", commit, "--", *paths) + json.dumps(self.c["stages"])).encode()).hexdigest()[:16]
        return self.trees[m, commit]

    def file(self, m, s): return f"{self.dir}/state/{m}.{s}.json"
    def read(self, m, s): return json.load(open(self.file(m, s))) if os.path.exists(self.file(m, s)) else {}
    def write(self, m, s, **kw):
        with self.lock:
            d = {**self.read(m, s), **kw}; f = self.file(m, s)
            with open(f + ".tmp", "w") as o: json.dump(d, o, indent=1)
            os.replace(f + ".tmp", f)

    def state(self, m, s, at, known):
        """The state of a stage when the base branch is at commit `at`. `known` keeps the answers for one table."""
        if (m, s) not in known: known[m, s] = self.compute(m, s, at, known)
        return known[m, s]

    def compute(self, m, s, at, known):
        now = self.tree(m, at); later = self.stages[self.stages.index(s):]
        if any(now in self.read(m, x).get("passed", []) for x in later): return "done"
        r = self.read(m, s)
        # Something else changed the module since: judge it again, whatever was recorded.
        if r.get("from") == now and r.get("status") in ("review", "escalated"): return r["status"]
        i = self.stages.index(s)
        if i and self.state(m, self.stages[i - 1], at, known) != "done": return "waiting"
        if self.c["stages"][i].get("order") == "deps" and any(self.state(d, s, at, known) != "done" for d in self.c["modules"][m].get("deps", [])): return "waiting"
        return "ready"

    def table(self):
        with self.lock: at = self.git("rev-parse", self.base); known = {}; return {m: {s: self.state(m, s, at, known) for s in self.stages} for m in self.c["modules"]}

    # The same cause in several modules is one problem, with the gates, the plugin or a dependency, not several.
    def paused(self, table):
        n = collections.Counter()
        for m, row in table.items():
            for s, x in row.items():
                if x == "escalated" and self.read(m, s).get("cause"): n[s, self.read(m, s)["cause"]] += 1
        return {s: cause for (s, cause), k in n.items() if k >= self.c.get("same_cause", 3)}

    def gates(self, m, s, cwd, work):
        """Run the gates up to stage s. Returns (None, "") or (stage, output of the gate that failed)."""
        os.makedirs(work, exist_ok=True); env = {**os.environ, "LOOP_MODULE": m, "LOOP_WORK": work, "LOOP_HERE": HERE}
        env["LOOP_DEPS"] = ",".join(self.closure(m))
        for st in self.c["stages"][:self.stages.index(s) + 1]:
            for g in st["gates"]:
                try: r = subprocess.run(["bash", "-c", g], cwd=cwd, env=env, capture_output=True, text=True, timeout=self.c.get("gate_seconds", 1800)); out, bad = r.stdout + r.stderr, r.returncode
                except subprocess.TimeoutExpired: out, bad = f"gate took longer than {self.c.get('gate_seconds', 1800)} s", 1
                with open(work + "/gates.log", "a") as f: f.write(f"$ {g}\n{out}\n")
                if bad: return st["name"], f"$ {g}\n{out}"
        return None, ""

    def closure(self, m):
        """The module after everything it depends on, in build order."""
        out = []
        def go(x):
            for d in self.c["modules"][x].get("deps", []): go(d)
            if x not in out: out.append(x)
        go(m); return out

    def causes(self, out):
        """The error lines without paths, names and numbers, so that the same problem looks the same in two places."""
        lines = [l for l in out.splitlines() if re.search(self.c.get("error", r"(?i)error|exception|fail"), l) and not l.startswith("$ ")] or out.splitlines()[-1:]
        return sorted({re.sub(r"'[^']*'|`[^`]*`|\S*/\S+|\d+", "_", l).strip()[:160] for l in lines})

    def unit(self, m, s):
        """Take one stage of one module as far as it goes without a person."""
        name = f"{m}.{s}"; branch = f"{self.c.get('branch', 'loop')}/{name}"; wt = f"{self.dir}/wt/{name}"; work = f"{self.dir}/work/{name}"
        with self.lock:
            start = self.git("rev-parse", self.base); at = self.tree(m, start); n = 1 + max([int(b.rsplit(".", 1)[1]) for b in self.git("branch", "--list", "--format=%(refname:short)", branch + ".*").split()], default=0); branch += f".{n}"
            if os.path.isdir(wt): self.git("worktree", "remove", "--force", wt)
            self.git("worktree", "add", "-q", "-b", branch, wt, start)
        def end(status, why, cause=None, **kw):
            self.write(m, s, status=status, why=why, cause=cause, branch=branch, log=work + "/gates.log", **{"from": at}, **kw); print(f"{name}: {status}, {why}", flush=True)
        seen = None; judge = lambda: self.gates(m, s, wt, work)
        for attempt in range(self.c.get("attempts", 4) + 1):
            failed, out = judge(); head = self.git("rev-parse", "HEAD", cwd=wt)
            if not failed:
                if head == start: self.write(m, s, passed=self.read(m, s).get("passed", []) + [at]); return end("done", "already passes, no edits needed")
                flags = json.loads(subprocess.run([sys.executable, HERE + "/guard.py", self.config_path, start, head, "--json"], cwd=wt, capture_output=True, text=True, check=True).stdout)
                if any(f["level"] == "stop" for f in flags): return end("escalated", "guard: " + "; ".join(sorted({f["what"] for f in flags if f["level"] == "stop"})), "guard", flags=flags)
                self.write(m, s, passed=self.read(m, s).get("passed", []) + [self.tree(m, head)]); end("review", f"passes after {attempt} attempt{'s' * (attempt != 1)}, {len(flags)} places to look at", flags=flags, attempts=attempt)
                if self.c.get("land"):
                    with self.lock: r = subprocess.run(["bash", "-c", self.c["land"]], cwd=wt, env={**os.environ, "LOOP_BASE": self.base}, capture_output=True, text=True)
                    if r.returncode: end("escalated", "does not merge: " + r.stderr.strip()[-200:])
                return
            now = (failed, self.causes(out)); why = f"{failed}: {now[1][0] if now[1] else 'no output'}"
            if self.stages.index(failed) < self.stages.index(s) and head == start: return end("escalated", f"an earlier stage no longer passes, {why}", now[1][0])
            if now == seen: return end("escalated", f"attempt {attempt} changed nothing about {why}", now[1][0])
            if attempt == self.c.get("attempts", 4): return end("escalated", f"{attempt} attempts, last {why}", now[1][0])
            seen = now; task = f"{work}/task.json"
            with open(task, "w") as f: json.dump({"module": m, "stage": s, "failed_gate": failed, "attempt": attempt + 1, "paths": self.c["modules"][m]["paths"], "deps": self.c["modules"][m].get("deps", []), "start": start, "output": out[-8000:], "log": work + "/gates.log"}, f, indent=1)
            try: w = subprocess.run(["bash", "-c", self.c["worker"]], cwd=wt, env={**os.environ, "LOOP_TASK": task, "LOOP_WORK": work, "LOOP_MODULE": m, "LOOP_STAGE": s, "LOOP_ATTEMPT": str(attempt + 1)}, capture_output=True, text=True, timeout=self.c.get("worker_seconds", 3600))
            except subprocess.TimeoutExpired: return end("escalated", "the worker ran out of time")
            with open(f"{work}/worker.{attempt + 1}.log", "w") as f: f.write(w.stdout + w.stderr)
            # A worker that needs a decision says so in this file instead of guessing.
            if os.path.exists(work + "/question.md"): q = open(work + "/question.md").read().strip(); os.rename(work + "/question.md", work + f"/question.{n}.md"); return end("escalated", "question: " + q[:300])
            if self.git("status", "--porcelain", cwd=wt): return end("escalated", "the worker left changes that it did not commit")

    def run(self, most):
        started = 0; busy = {}
        with cf.ThreadPoolExecutor(self.c.get("parallel", 2)) as pool:
            while True:
                table = self.table(); stop = self.paused(table)
                # Reviews are the scarce part: hand out no more than people can read.
                open_reviews = sum(x == "review" for row in table.values() for x in row.values())
                ready = [(m, s) for m, row in table.items() if m not in busy.values() for s, x in row.items() if x == "ready" and s not in stop]
                for m, s in ready:
                    if len(busy) >= self.c.get("parallel", 2) or started >= most or open_reviews + len(busy) >= self.c.get("open_reviews", 10): break
                    if m in busy.values(): continue
                    busy[pool.submit(self.unit, m, s)] = m; started += 1
                if not busy: break
                for f in cf.wait(busy, return_when=cf.FIRST_COMPLETED).done: busy.pop(f); f.result()
        for s, cause in self.paused(self.table()).items(): print(f"paused {s}: the same cause in {self.c.get('same_cause', 3)} modules or more: {cause}")

def main(a):
    if len(a) < 2: sys.exit(__doc__)
    l = Loop(a[0]); l.config_path = os.path.abspath(a[0])
    if a[1] == "status":
        for m, row in l.table().items():
            print(f"{m:16}", "  ".join(f"{s} {x:9}" for s, x in row.items()))
            for s, x in row.items():
                if x in ("escalated", "review"): r = l.read(m, s); print(f"    {s}: {r['why']}  [{r['branch']}]")
    elif a[1] == "run": l.run(int(a[a.index("--max") + 1]) if "--max" in a else 10**6)
    elif a[1] == "check":
        failed, out = l.gates(a[2], a[3], os.getcwd(), f"{l.dir}/work/check.{a[2]}"); print(out[-8000:] if failed else f"{a[2]}: passes {a[3]} and what comes before"); sys.exit(bool(failed))
    elif a[1] == "retry": l.write(a[2], a[3], status=None, why=None, cause=None)
    else: sys.exit(__doc__)
if __name__ == "__main__": main(sys.argv[1:])
