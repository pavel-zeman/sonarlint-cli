/**
 * Replacement of the tool used by the tests. It prints its arguments and returns the exit code given by the last one.
 */
public class TestCli {

  public static void main(String... args) {
    System.out.print(String.join("|", args));
    System.err.println("Log of the tool");
    System.exit(args.length == 0 ? 0 : Integer.parseInt(args[args.length - 1]));
  }
}
