else if (input.startsWith("type ")) {

    String command = input.substring(5);

    if (command.equals("echo") ||
        command.equals("exit") ||
        command.equals("type")) {

        System.out.println(command + " is a shell builtin");
    }
    else {

        String pathEnv = System.getenv("PATH");
        String[] directories = pathEnv.split(File.pathSeparator);

        boolean found = false;

        for (String dir : directories) {

            Path executablePath = Path.of(dir, command);

            if (Files.exists(executablePath)
                    && Files.isExecutable(executablePath)) {

                System.out.println(command + " is " + executablePath);

                found = true;
                break;
            }
        }

        if (!found) {
            System.out.println(command + ": not found");
        }
    }
}