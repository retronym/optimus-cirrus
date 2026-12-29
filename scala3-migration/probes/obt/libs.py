"""libs.py: fetch the libraries the buildtool needs beyond those of the platform, and write the class paths the other scripts read.
The export doesn't say which versions it is built with. These are the latest that have the packages the sources import, under licenses that need no key."""
from common import *
CORE=['com.google.cloud.tools:jib-core:0.28.4']
# lsp4j needs an older gson than jsonschema2pojo asks for.
APP='''org.scala-sbt:zinc_2.13:1.13.1 org.scala-sbt:compiler-bridge_2.13:1.13.1 io.get-coursier:coursier_2.13:2.1.27
ch.epfl.scala:bsp4j:2.1.0 org.eclipse.jgit:org.eclipse.jgit:7.3.0.202506031305-r com.google.jimfs:jimfs:1.3.1 net.openhft:zero-allocation-hashing:0.16 org.fusesource.jansi:jansi:2.4.1
net.java.dev.jna:jna-platform:5.14.0 com.typesafe.akka:akka-http_2.13:10.2.10 com.typesafe.akka:akka-http-spray-json_2.13:10.2.10 com.typesafe.akka:akka-stream_2.13:2.6.20
nl.grons:metrics4-scala_2.13:4.3.4 org.hamcrest:hamcrest:2.2 com.google.inject:guice:7.0.0 com.google.inject.extensions:guice-assistedinject:7.0.0 org.jctools:jctools-core:4.0.5 org.hdrhistogram:HdrHistogram:2.2.2 com.samskivert:jmustache:1.16
org.freemarker:freemarker:2.3.34 org.apache.velocity:velocity-engine-core:2.4.1 org.apache.avro:avro-compiler:1.11.4 org.jsonschema2pojo:jsonschema2pojo-core:1.2.2
org.scalaxb:scalaxb_2.13:1.12.5 org.apache.cxf:cxf-tools-wsdlto-core:3.5.9 org.apache.cxf:cxf-tools-wsdlto-databinding-jaxb:3.5.9 org.apache.cxf:cxf-tools-wsdlto-frontend-jaxws:3.5.9'''.split()
import platform as _p
PROTOC=('osx' if sys.platform=='darwin' else 'linux')+'-'+('aarch_64' if _p.machine() in('arm64','aarch64') else 'x86_64')
def module(jar): return re.sub(r'(_2\.13|_3)?-\d[^/]*$','',os.path.basename(jar))
def fetch(roots,have):
    r=subprocess.run(['coursier','fetch','-q','--force-version','com.google.code.gson:gson:2.10.1','-E','org.scala-lang:scala-library','-E','org.scala-lang:scala3-library_3','-E','org.scala-lang:scala-compiler','-E','org.scala-lang:scala-reflect']+roots,capture_output=True,text=True)
    if r.returncode: sys.exit(r.stderr[-2000:])
    return [j for j in r.stdout.split() if module(j) not in have]
have={module(j) for j in LIBS['213'].split(':')}
core=fetch(CORE,have); write(JIB,'\n'.join(core)+'\n')
app=fetch(APP,have|{module(j) for j in core}); write(APPLIBS,'\n'.join(app)+'\n')
print(len(core),'libraries for all modules,',len(app),'for app')
# The DHT client's messages are generated.
import urllib.request
exe=W+'/protoc'
if not os.path.exists(exe): urllib.request.urlretrieve(f'https://repo1.maven.org/maven2/com/google/protobuf/protoc/3.25.3/protoc-3.25.3-{PROTOC}.exe',exe)
os.chmod(exe,0o755); d=R+'/optimus/dht/projects/common3/src/main/proto'; os.makedirs(PROTO,exist_ok=True)
subprocess.run([exe,'-I'+d,'--java_out='+PROTO]+glob.glob(d+'/*.proto'),check=True)
