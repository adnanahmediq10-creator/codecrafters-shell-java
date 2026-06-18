import java.util.Scanner;
import java.util.ArrayList;
import java.util.List;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

public class Main {

    private static Path currentDirectory =
            Path.of(System.getProperty("user.dir")).toAbsolutePath();

    private static Path findExecutable(String command) {
        String pathEnv = System.getenv("PATH");

        if (pathEnv == null) {
            return null;
        }

        String[] directories = pathEnv.split(File.pathSeparator);

        for (String dir : directories) {
            Path executablePath = Path.of(dir, command);

            if (Files.exists(executablePath)
                    && Files.isExecutable(executablePath)) {
                return executablePath;
            }
        }

        return null;
    }

    private static String[] parseCommand(String line) {
    List<String> tokens = new ArrayList<>();

    StringBuilder current = new StringBuilder();

    boolean inSingleQuote = false;
    boolean inDoubleQuote = false;

    for (int i = 0; i < line.length(); i++) {
    char ch = line.charAt(i);

    // Backslashes inside double quotes
    if (inDoubleQuote && ch == '\\') {

        if (i + 1 < line.length()) {
            char next = line.charAt(i + 1);

            if (next == '"' || next == '\\') {
                current.append(next);
                i++;
                continue;
            }
        }

        current.append('\\');
        continue;
    }

    // Backslashes outside quotes
    if (ch == '\\' && !inSingleQuote && !inDoubleQuote) {

        if (i + 1 < line.length()) {
            current.append(line.charAt(i + 1));
            i++;
        }

        continue;
    }

    if (ch == '\'' && !inDoubleQuote) {
        inSingleQuote = !inSingleQuote;
        continue;
    }

    if (ch == '"' && !inSingleQuote) {
        inDoubleQuote = !inDoubleQuote;
        continue;
    }

    if (Character.isWhitespace(ch)
            && !inSingleQuote
            && !inDoubleQuote) {

        if (current.length() > 0) {
            tokens.add(current.toString());
            current.setLength(0);
        }
    } else {
        current.append(ch);
    }
}

    if (current.length() > 0) {
        tokens.add(current.toString());
    }

    return tokens.toArray(new String[0]);
}

    public static void main(String[] args) throws Exception {

        Scanner scanner = new Scanner(System.in);

        while (true) {

            System.out.print("$ ");

            String input = scanner.nextLine();

            String[] parts = parseCommand(input);

            if (parts.length == 0) {
                continue;
            }

            if (parts[0].equals("exit")) {
                break;
            }

            else if (parts[0].equals("pwd")) {
                System.out.println(currentDirectory);
            }

            else if (parts[0].equals("cd")) {

                if (parts.length < 2) {
                    continue;
                }

                String directory = parts[1];

                Path target;

                if (directory.equals("~")) {

                    target = Path.of(System.getenv("HOME"));

                } else if (Path.of(directory).isAbsolute()) {

                    target = Path.of(directory);

                } else {

                    target = currentDirectory.resolve(directory);
                }

                target = target.normalize();

                if (Files.exists(target) && Files.isDirectory(target)) {
                    currentDirectory = target;
                } else {
                    System.out.println(
                            "cd: " + directory + ": No such file or directory"
                    );
                }
            }

            else if (parts[0].equals("echo")) {

                StringBuilder output = new StringBuilder();

                for (int i = 1; i < parts.length; i++) {
                    if (i > 1) {
                        output.append(" ");
                    }
                    output.append(parts[i]);
                }

                System.out.println(output);
            }

            else if (parts[0].equals("type")) {

                if (parts.length < 2) {
                    continue;
                }

                String command = parts[1];

                if (command.equals("echo")
                        || command.equals("exit")
                        || command.equals("type")
                        || command.equals("pwd")
                        || command.equals("cd")) {

                    System.out.println(command + " is a shell builtin");
                } else {

                    Path executable = findExecutable(command);

                    if (executable != null) {
                        System.out.println(command + " is " + executable);
                    } else {
                        System.out.println(command + ": not found");
                    }
                }
            }

            else {

                String commandName = parts[0];

                Path executable = findExecutable(commandName);

                if (executable != null) {

                    ProcessBuilder pb = new ProcessBuilder(parts);

                    pb.directory(currentDirectory.toFile());

                    pb.inheritIO();

                    Process process = pb.start();
                    process.waitFor();

                } else {
                    System.out.println(commandName + ": command not found");
                }
            }
        }

        scanner.close();
    }
}