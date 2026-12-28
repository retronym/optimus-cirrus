# proto.sh <dir>: Java sources of priql's protobuf messages, from the protoc that matches protobuf-java 3.25.3
R=$(git -C $(dirname $0) rev-parse --show-toplevel)/optimus/platform/projects; P=$(coursier fetch --intransitive com.google.protobuf:protoc:3.25.3,classifier=osx-aarch_64,ext=exe,type=exe -A exe); chmod +x $P
grep -h '^import' $(find $R/priql/src/main -name '*.proto')
$P -I$R/priql/src/main/resources --java_out=$1 $(cd $R/priql/src/main/resources && find . -name '*.proto' | sed 's|^\./||')
