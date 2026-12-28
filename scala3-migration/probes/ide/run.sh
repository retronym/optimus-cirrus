# run.sh: what IntelliJ's Scala plugin sees of code that an entity plugin has changed, and which dotc 3.9.0 flags can enforce
# a restricted language. Reads the installed Scala plugin's jars and does not start the IDE or touch its settings.
# IJ=<Scala plugin directory> overrides the default. Needs probes/corpus/resolve.sh to have run.
H=$(cd $(dirname $0) && pwd); P=$H/..; S=${S3_WORK:?set S3_WORK to a scratch directory}; W=$(mktemp -d $S/ideprobe.XXXX); J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin
IJ=${IJ:-$(ls -d ~/Library/Application\ Support/JetBrains/IntelliJIdea*/plugins/Scala | sort -V | tail -1)}; L3=$(cat $S/corpus/libs-3.cp)
D() { $J/java -Xss8m -cp "$L3" dotty.tools.dotc.Main -color:never -usejavacp "$@"; }
IJP=$IJ/lib/jps/compiler-plugin-3.3.jar; mkdir -p $W/{plug,lib,a,dec,dec2,qlib,quser,flags}
echo "Scala plugin: $(unzip -p "$IJ/lib/pluginXml.jar" META-INF/plugin.xml 2>/dev/null | grep -m1 -o '<version>[^<]*')"
{ D -nowarn -d $W/plug $(ls $P/plugin/src/*.scala | grep -vE '/(Api|CheckLoom|Ide)\.scala'); cp $P/plugin/res/plugin.properties $W/plug/
$J/javac -d $W/lib $P/plugin/user/*.java; D -classpath $W/lib -d $W/lib $P/plugin/user/Lib.scala; touch $W/lib.done
D -classpath $W/lib -Xplugin:$W/plug -d $W/a $H/Entity.scala
D -classpath "$IJ/lib/scalaCommunity.jar" -d $W/dec $H/Decompile.scala
echo "== entity compiled with the plugin, as IntelliJ decompiles its TASTy"
$J/java -cp "$W/dec:$IJ/lib/scalaCommunity.jar:$IJ/lib/tasty-core_3-3.9.0.jar:$L3" Decompile $W/a/ideprobe/*.tasty; } > $W/1.txt 2>&1 &
{ D -nowarn -d $W/qlib $P/priql/common/*.scala $P/priql/scala-3t/*.scala; D -nowarn -classpath $W/qlib -d $W/quser $P/priql/user/*.scala
echo "== types that IntelliJ's compiler plugin reports for transparent inline map with new { } rows"
D -classpath $W/qlib:$W/quser -Xplugin:"$IJP" -Xplugin-require:intellij-compiler-plugin -Ystop-after:intellij-typer $P/priql/user-plain/PlainQ.scala | grep -o '<type>.*</type>'
while [ ! -e $W/lib.done ]; do sleep 1; done; echo "== the same, together with another plugin that adds a phase before typer"; D -classpath $W/lib -Xplugin:$W/plug -Xplugin:"$IJP" -Xplugin-require:intellij-compiler-plugin -d $W/quser $H/Entity.scala | grep -o '<type>.*</type>'; } > $W/2.txt 2>&1 &
{ echo "== dotc 3.9.0 flags"; D -d $W/dec2 $H/Flags.scala; $J/java -Xss8m -cp "$W/dec2:$L3" Flags $H/flags/cases.txt $W/flags; } > $W/3.txt 2>&1 & wait
cat $W/[123].txt
