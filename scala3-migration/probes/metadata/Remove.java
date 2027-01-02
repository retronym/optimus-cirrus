import java.nio.file.Path;
import java.util.Arrays;

/** Removes classes from the metadata files in a directory, as OBT does. */
class Remove {
  public static void main(String[] args) {
    new optimus.tools.metadata.updater.JsonUpdaterReflectiveStub().accept(Path.of(args[0]), Arrays.copyOfRange(args, 1, args.length));
  }
}
