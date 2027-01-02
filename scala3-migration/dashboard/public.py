# Usage: public.py <out.html>   Builds the public copy of the dashboard as one file with its data inside, for the pull request's artifact.
import datetime, glob, json, os, re, subprocess, sys
out = os.path.abspath(sys.argv[1]); os.chdir(os.path.dirname(os.path.abspath(__file__)))
read = lambda f: open(f, encoding="utf-8").read()
page = re.sub(r'<meta name="dash-[^>]*>\n?', "", read("index.html"))
def data(f):
    d = json.loads(read(f)); return d if isinstance(d, list) else d.get("rows", d.get("data", d))
sets = {os.path.basename(f)[:-5]: data(f) for f in sorted(glob.glob("*.json"))}
at = datetime.datetime.now(datetime.timezone.utc).strftime("%-d %B %Y, %H:%M UTC"); rev = subprocess.check_output(["git", "rev-parse", "--short", "HEAD"], text=True).strip()
note = f'<p class="s3-small" style="margin:0 0 12px">Public copy made {at}, at commit {rev}.</p>'
html = f'''<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>Optimus on Scala 3: migration spike</title>
<style>{read("public.css")}</style></head><body><main>{note}
<script type="application/json" id="dash-data">{json.dumps(sets, ensure_ascii=False).replace("<", chr(92) + "u003c")}</script>
{page.replace("<script>", "<script>" + chr(10) + read("public.js"), 1)}
</main></body></html>'''
bad = re.findall(r"/Users/\S*|/private/tmp\S*|[\w.]+@[\w-]+\.\w+|claude\.ai/\S*|github\.com/retronym/research\S*|local_[0-9a-f]{8}", html)
if bad: sys.exit(f"not for the public: {sorted(set(bad))[:10]}")
if re.search(r'''src=["']https?:|<link[^>]*href=["']https?:|fetch\(|@import''', html): sys.exit("the page loads something from elsewhere")
open(out, "w", encoding="utf-8").write(html); print(f"{out}: {len(html.encode()) // 1024} KB, {len(sets)} data sets")
