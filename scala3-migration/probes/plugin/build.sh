#!/bin/bash
# build.sh <classpath of the Scala 3 compiler> <out>: builds the plugin. The error catalogue is the one that the 2.13 plugin uses, compiled from its sources.
H=$(cd $(dirname $0) && pwd); A=$H/../../../optimus/platform/projects/alarms/src/main/scala/optimus/tools/scalacplugins/entity; mkdir -p $2
java=${JAVA_HOME:-$HOME/.sdkman/candidates/java/21.0.12+1.1-tem}/bin/java
$java -Xss8m -cp "$1" dotty.tools.dotc.Main -color:never -nowarn -classpath "$1" -d $2 $H/src/{LateInfo,KeyMembers,QueryMembers,StoredFields,NestedEntities,EntityProbe,OptimusEntities,MetadataFiles,ClassRecords,DelayedInitBodies,AutoAsync,LocationTags,EmbeddableMembers,Alarms,DefinitionChecks,TypedChecks}.scala \
  $A/{OptimusPhases,OptimusPhaseInfo,StagingPhase}.scala $A/reporter/{OptimusAlarmBuilders,OptimusMessageRegistry,OptimusMacroType}.scala $(ls $A/reporter/*Alarm*.scala | grep -v 'Builders\|Dumper') $A/../../../exceptions/{RTListStatic.scala,RTExceptionInterface.java} && cp $H/res/plugin.properties $2/
