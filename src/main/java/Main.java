import java.util.Scanner;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.ArrayList;

public class Main {

    private static Path findExecutable(String command) {
        String pathEnv = System.getenv("PATH");

        if (pathEnv == null) {
            return null;
        }

        String[] directories = pathEnv.split(File.pathSeparator);

        for (String dir : directories) {
            Path executablePath = Path.of(dir, command);

            if (Files.exists(executablePath) && Files.isExecutable(executablePath)) {
                return executablePath;
            }
        }

        return null;
    }

    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);

        while (true) {
            System.out.print("$ ");

            String input = scanner.nextLine();

            if (input.equals("exit")) {
                break;
            }

            else if (input.startsWith("echo ")) {
                System.out.println(input.substring(5));
            }

            else if (input.startsWith("type ")) {
                String command = input.substring(5);

                if (command.equals("echo")
                        || command.equals("exit")
                        || command.equals("type")) {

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
                String[] parts = input.split(" ");
                String commandName = parts[0];

                Path executable = findExecutable(commandName);

                if (executable != null) {

                    List<String> command = new ArrayList<>();
                    command.add(commandName);

                    for (int i = 1; i < parts.length; i++) {
                        command.add(parts[i]);
                    }

                    ProcessBuilder pb = new ProcessBuilder(command);

                    pb.directory(executable.getParent().toFile());

                    pb.environment().put(
                            "PATH",
                            executable.getParent().toString()
                                    + File.pathSeparator
                                    + System.getenv("PATH"));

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