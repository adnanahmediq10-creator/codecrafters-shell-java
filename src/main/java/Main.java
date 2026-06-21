import java.util.Scanner;
import java.util.ArrayList;
import java.util.List;
import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.jline.reader.Candidate;
import org.jline.reader.Completer;
import org.jline.reader.LineReader;
import org.jline.reader.LineReaderBuilder;
import org.jline.reader.ParsedLine;
import org.jline.reader.impl.completer.StringsCompleter;
import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;

public class Main {

    private static Path currentDirectory =
            Path.of(System.getProperty("user.dir")).toAbsolutePath();

    private static final java.util.Map<String, String> commandCompletions = new java.util.HashMap<>();

    private static class BackgroundJob {
        final int number;
        final long pid;
        final String command;
        final Process process;

        BackgroundJob(int number, long pid, String command, Process process) {
            this.number = number;
            this.pid = pid;
            this.command = command;
            this.process = process;
        }
    }

    private static final java.util.List<BackgroundJob> backgroundJobs = new java.util.ArrayList<>();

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

    private static int getNextJobNumber() {
        if (backgroundJobs.isEmpty()) {
            return 1;
        }
        int maxJobNum = 0;
        for (BackgroundJob job : backgroundJobs) {
            if (job.number > maxJobNum) {
                maxJobNum = job.number;
            }
        }
        return maxJobNum + 1;
    }

    private static boolean isBuiltin(String command) {
        return command.equals("echo")
                || command.equals("exit")
                || command.equals("type")
                || command.equals("pwd")
                || command.equals("cd")
                || command.equals("complete")
                || command.equals("jobs");
    }

    private static String executeBuiltin(List<String> commandParts, PrintStream originalOut, PrintStream originalErr) throws Exception {
        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
        PrintStream capturedOut = new PrintStream(baos);
        PrintStream previousOut = System.out;
        PrintStream previousErr = System.err;
        
        try {
            System.setOut(capturedOut);
            System.setErr(capturedOut);
            
            String commandName = commandParts.get(0);
            
            if (commandName.equals("echo")) {
                StringBuilder output = new StringBuilder();
                for (int i = 1; i < commandParts.size(); i++) {
                    if (i > 1) {
                        output.append(" ");
                    }
                    output.append(commandParts.get(i));
                }
                System.out.println(output);
            } else if (commandName.equals("pwd")) {
                System.out.println(currentDirectory);
            } else if (commandName.equals("type")) {
                if (commandParts.size() < 2) {
                    System.out.println("type: usage: type [-a] name [name ...]");
                } else {
                    String command = commandParts.get(1);
                    if (command.equals("echo")
                            || command.equals("exit")
                            || command.equals("type")
                            || command.equals("pwd")
                            || command.equals("cd")
                            || command.equals("complete")
                            || command.equals("jobs")) {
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
            }
            
            capturedOut.flush();
            return baos.toString();
        } finally {
            System.setOut(previousOut);
            System.setErr(previousErr);
            capturedOut.close();
        }
    }

    private static void reapAndDisplayCompletedJobs() {
        // Find completed jobs
        List<BackgroundJob> completedJobs = new ArrayList<>();
        for (BackgroundJob job : backgroundJobs) {
            if (!job.process.isAlive()) {
                completedJobs.add(job);
            }
        }
        
        if (completedJobs.isEmpty()) {
            return;
        }
        
        // Sort by job number
        completedJobs.sort((a, b) -> Integer.compare(a.number, b.number));
        
        // Find highest and second-highest job numbers among ALL current jobs
        int highestJobNum = -1;
        int secondHighestJobNum = -1;
        
        for (BackgroundJob job : backgroundJobs) {
            if (job.number > highestJobNum) {
                secondHighestJobNum = highestJobNum;
                highestJobNum = job.number;
            } else if (job.number > secondHighestJobNum) {
                secondHighestJobNum = job.number;
            }
        }
        
        // Display completed jobs
        for (BackgroundJob job : completedJobs) {
            char marker = ' ';
            
            if (job.number == highestJobNum) {
                marker = '+';
            } else if (job.number == secondHighestJobNum) {
                marker = '-';
            }
            
            String status = String.format("%-24s", "Done");
            String command = job.command;
            if (command.endsWith(" &")) {
                command = command.substring(0, command.length() - 2);
            }
            
            System.out.println("[" + job.number + "]" + marker + "  " + status + command);
        }
        
        // Remove completed jobs
        backgroundJobs.removeAll(completedJobs);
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

    if (ch == '|' && !inSingleQuote && !inDoubleQuote) {
        if (current.length() > 0) {
            tokens.add(current.toString());
            current.setLength(0);
        }
        tokens.add("|");
        continue;
    }

    if (ch == '>' && !inSingleQuote && !inDoubleQuote) {
        String opPrefix = "";
        String curStr = current.toString();
        if (curStr.equals("1") || curStr.equals("2")) {
            opPrefix = curStr;
            current.setLength(0);
        } else if (current.length() > 0) {
            tokens.add(curStr);
            current.setLength(0);
        }

        StringBuilder op = new StringBuilder(opPrefix).append('>');
        if (i + 1 < line.length() && line.charAt(i + 1) == '>') {
            op.append('>');
            i++;
        }
        tokens.add(op.toString());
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

        Terminal terminal = TerminalBuilder.builder()
                .system(true)
                .dumb(true)
                .build();

        org.jline.reader.impl.DefaultParser parser = new org.jline.reader.impl.DefaultParser();
        parser.setEscapeChars(new char[0]);
        parser.setQuoteChars(new char[0]);

        LineReader reader = LineReaderBuilder.builder()
                .terminal(terminal)
                .parser(parser)
                .completer(new Completer() {
                    private String lastCompletionWord = "";
                    private int tabCount = 0;

                    private String getLongestCommonPrefix(java.util.Collection<String> strs) {
                        if (strs == null || strs.isEmpty()) {
                            return "";
                        }
                        String prefix = strs.iterator().next();
                        for (String s : strs) {
                            while (s.indexOf(prefix) != 0) {
                                prefix = prefix.substring(0, prefix.length() - 1);
                                if (prefix.isEmpty()) {
                                    return "";
                                }
                            }
                        }
                        return prefix;
                    }

                    @Override
                    public void complete(LineReader reader, ParsedLine line, List<Candidate> candidates) {
                        String word = line.word();
                        if (line.wordIndex() > 0) {
                            if (line.words().size() > 0) {
                                String cmd = line.words().get(0);
                                if (commandCompletions.containsKey(cmd)) {
                                    String scriptPath = commandCompletions.get(cmd);
                                    try {
                                        String wordBeingCompleted = line.word();
                                        String precedingWord = "";
                                        int precedingIndex = line.wordIndex() - 1;
                                        if (precedingIndex >= 0 && precedingIndex < line.words().size()) {
                                            precedingWord = line.words().get(precedingIndex);
                                        }

                                        ProcessBuilder pb = new ProcessBuilder(
                                            scriptPath,
                                            cmd,
                                            wordBeingCompleted,
                                            precedingWord
                                        );
                                        String fullLine = line.line();
                                        int charCursor = line.cursor();
                                        int byteCursor = fullLine.substring(0, charCursor).getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
                                        pb.environment().put("COMP_LINE", fullLine);
                                        pb.environment().put("COMP_POINT", String.valueOf(byteCursor));
                                        Process p = pb.start();
                                        p.waitFor();
                                         java.util.List<String> scriptCandidates = new java.util.ArrayList<>();
                                         java.io.BufferedReader br = new java.io.BufferedReader(
                                            new java.io.InputStreamReader(p.getInputStream())
                                         );
                                         String outputLine;
                                         while ((outputLine = br.readLine()) != null) {
                                             outputLine = outputLine.trim();
                                             if (!outputLine.isEmpty()) {
                                                 scriptCandidates.add(outputLine);
                                             }
                                         }

                                         if (scriptCandidates.isEmpty()) {
                                             lastCompletionWord = "";
                                             tabCount = 0;
                                             return;
                                         }

                                         if (scriptCandidates.size() == 1) {
                                             candidates.add(new Candidate(scriptCandidates.get(0)));
                                             lastCompletionWord = "";
                                             tabCount = 0;
                                             return;
                                         }

                                         String lcp = getLongestCommonPrefix(scriptCandidates);
                                         if (lcp.length() > wordBeingCompleted.length()) {
                                             for (String match : scriptCandidates) {
                                                 candidates.add(new Candidate(match));
                                             }
                                             lastCompletionWord = "";
                                             tabCount = 0;
                                             return;
                                         }

                                         String currentLine = line.line();
                                         if (currentLine.equals(lastCompletionWord)) {
                                             tabCount++;
                                         } else {
                                             lastCompletionWord = currentLine;
                                             tabCount = 1;
                                         }

                                         if (tabCount == 1) {
                                             return;
                                         } else if (tabCount >= 2) {
                                             java.util.Set<String> displayNames = new java.util.TreeSet<>(scriptCandidates);

                                             reader.getTerminal().writer().println();
                                             reader.getTerminal().writer().print(String.join("  ", displayNames));
                                             reader.getTerminal().writer().println();
                                             reader.getTerminal().writer().flush();
                                             reader.callWidget(LineReader.REDRAW_LINE);
                                             reader.callWidget(LineReader.REDISPLAY);

                                             candidates.add(new Candidate(wordBeingCompleted, wordBeingCompleted, null, null, null, null, false));
                                             lastCompletionWord = "";
                                             tabCount = 0;
                                         }
                                    } catch (Exception e) {
                                        // Ignore
                                    }
                                    return;
                                }
                            }
                            String dirPathStr = "";
                            String prefix = word;
                            int lastSlash = word.lastIndexOf('/');
                            if (lastSlash == -1) {
                                lastSlash = word.lastIndexOf('\\');
                            }

                            File searchDir;
                            if (lastSlash != -1) {
                                dirPathStr = word.substring(0, lastSlash + 1);
                                prefix = word.substring(lastSlash + 1);
                                Path searchPath = currentDirectory.resolve(dirPathStr);
                                searchDir = searchPath.normalize().toFile();
                            } else {
                                searchDir = currentDirectory.toFile();
                            }

                            java.util.List<File> matchedFiles = new java.util.ArrayList<>();
                            if (searchDir.exists() && searchDir.isDirectory()) {
                                File[] files = searchDir.listFiles();
                                if (files != null) {
                                    for (File f : files) {
                                        if (f.getName().startsWith(prefix)) {
                                            matchedFiles.add(f);
                                        }
                                    }
                                }
                            }

                            if (matchedFiles.isEmpty()) {
                                lastCompletionWord = "";
                                tabCount = 0;
                                return;
                            }

                            if (matchedFiles.size() == 1) {
                                File f = matchedFiles.get(0);
                                String candidateValue = dirPathStr + f.getName();
                                if (f.isDirectory()) {
                                    candidates.add(new Candidate(candidateValue + "/", f.getName() + "/", null, null, null, null, false));
                                } else {
                                    candidates.add(new Candidate(candidateValue));
                                }
                                lastCompletionWord = "";
                                tabCount = 0;
                                return;
                            }

                            // Multiple matches!
                            // Let's compute the LCP of the completed values
                            java.util.List<String> completedValues = new java.util.ArrayList<>();
                            for (File f : matchedFiles) {
                                String val = dirPathStr + f.getName();
                                if (f.isDirectory()) {
                                    val += "/";
                                }
                                completedValues.add(val);
                            }

                            String lcp = getLongestCommonPrefix(completedValues);
                            if (lcp.length() > word.length()) {
                                // JLine will complete up to LCP
                                for (File f : matchedFiles) {
                                    String candidateValue = dirPathStr + f.getName();
                                    if (f.isDirectory()) {
                                        candidates.add(new Candidate(candidateValue + "/", f.getName() + "/", null, null, null, null, false));
                                    } else {
                                        candidates.add(new Candidate(candidateValue));
                                    }
                                }
                                lastCompletionWord = "";
                                tabCount = 0;
                                return;
                            }

                            // LCP is equal to word length. Trigger double-tab logic!
                            String currentLine = line.line();
                            if (currentLine.equals(lastCompletionWord)) {
                                tabCount++;
                            } else {
                                lastCompletionWord = currentLine;
                                tabCount = 1;
                            }

                            if (tabCount == 1) {
                                // Ring the bell by leaving candidates empty
                                return;
                            } else if (tabCount >= 2) {
                                // Sort alphabetically
                                java.util.Set<String> displayNames = new java.util.TreeSet<>();
                                for (File f : matchedFiles) {
                                    String name = f.getName();
                                    if (f.isDirectory()) {
                                        name += "/";
                                    }
                                    displayNames.add(name);
                                }

                                reader.getTerminal().writer().println();
                                reader.getTerminal().writer().print(String.join("  ", displayNames));
                                reader.getTerminal().writer().println();
                                reader.getTerminal().writer().flush();
                                reader.callWidget(LineReader.REDRAW_LINE);
                                reader.callWidget(LineReader.REDISPLAY);

                                // Add a dummy candidate to prevent default beep or trailing space
                                candidates.add(new Candidate(word, word, null, null, null, null, false));
                                lastCompletionWord = "";
                                tabCount = 0;
                            }
                            return;
                        }

                        List<String> commands = new ArrayList<>();
                        commands.add("echo");
                        commands.add("exit");
                        commands.add("pwd");
                        commands.add("cd");
                        commands.add("type");
                        commands.add("complete");
                        commands.add("jobs");

                        String pathEnv = System.getenv("PATH");
                        if (pathEnv != null) {
                            String[] dirs = pathEnv.split(File.pathSeparator);
                            for (String pathDir : dirs) {
                                File dir = new File(pathDir);
                                if (dir.exists() && dir.isDirectory()) {
                                    File[] files = dir.listFiles();
                                    if (files != null) {
                                        for (File f : files) {
                                            if (f.isFile() && f.canExecute()) {
                                                commands.add(f.getName());
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        java.util.Set<String> uniqueMatches = new java.util.TreeSet<>();
                        for (String cmd : commands) {
                            if (cmd.startsWith(word)) {
                                uniqueMatches.add(cmd);
                            }
                        }

                        if (uniqueMatches.isEmpty()) {
                            lastCompletionWord = "";
                            tabCount = 0;
                            return;
                        }

                        if (uniqueMatches.size() == 1) {
                            candidates.add(new Candidate(uniqueMatches.iterator().next()));
                            lastCompletionWord = "";
                            tabCount = 0;
                            return;
                        }

                        // Multiple matches!
                        String lcp = getLongestCommonPrefix(uniqueMatches);
                        if (lcp.length() > word.length()) {
                            // We can complete to the longest common prefix!
                            // JLine will automatically complete the line up to the LCP if we return all matches.
                            for (String match : uniqueMatches) {
                                candidates.add(new Candidate(match));
                            }
                            lastCompletionWord = "";
                            tabCount = 0;
                            return;
                        }

                        // LCP is equal to word (meaning it's ambiguous and can't be completed further).
                        // Use double-tab tracking logic!
                        String currentLine = line.line();
                        if (currentLine.equals(lastCompletionWord)) {
                            tabCount++;
                        } else {
                            lastCompletionWord = currentLine;
                            tabCount = 1;
                        }

                        if (tabCount == 1) {
                            // Ring the bell by leaving candidates list empty (so JLine automatically beeps)
                            return;
                        } else if (tabCount >= 2) {
                            reader.getTerminal().writer().println();
                            reader.getTerminal().writer().print(String.join("  ", uniqueMatches));
                            reader.getTerminal().writer().println();
                            reader.getTerminal().writer().flush();
                            reader.callWidget(LineReader.REDRAW_LINE);
                            reader.callWidget(LineReader.REDISPLAY);
                            candidates.add(new Candidate(word, word, null, null, null, null, false)); // Prevent JLine from beeping and appending a space
                            lastCompletionWord = "";
                            tabCount = 0;
                        }
                    }
                })
                .build();

        try {
            while (true) {

                // Reap completed jobs before showing prompt
                reapAndDisplayCompletedJobs();

                String input;
                try {
                    input = reader.readLine("$ ");
                } catch (org.jline.reader.UserInterruptException e) {
                    continue;
                } catch (org.jline.reader.EndOfFileException e) {
                    break;
                }

                String[] parts = parseCommand(input);

            List<String> commandParts = new ArrayList<>();
            File stdoutFile = null;
            String stdoutOp = null;
            File stderrFile = null;
            String stderrOp = null;

            // Find all pipe indices
            List<Integer> pipeIndices = new ArrayList<>();
            for (int i = 0; i < parts.length; i++) {
                if (parts[i].equals("|")) {
                    pipeIndices.add(i);
                }
            }

            // Parse pipeline stages
            List<List<String>> pipelineStages = new ArrayList<>();
            int startIdx = 0;
            
            for (Integer pipeIdx : pipeIndices) {
                List<String> stage = new ArrayList<>();
                for (int i = startIdx; i < pipeIdx; i++) {
                    String token = parts[i];
                    if (token.equals(">") || token.equals("1>") || token.equals(">>") || token.equals("1>>") ||
                        token.equals("2>") || token.equals("2>>")) {
                        // Skip redirections in middle stages
                        i++;
                    } else {
                        stage.add(token);
                    }
                }
                if (!stage.isEmpty()) {
                    pipelineStages.add(stage);
                }
                startIdx = pipeIdx + 1;
            }
            
            // Parse the final stage (after last pipe or entire command if no pipes)
            List<String> finalStage = new ArrayList<>();
            for (int i = startIdx; i < parts.length; i++) {
                String token = parts[i];
                if (token.equals(">") || token.equals("1>") || token.equals(">>") || token.equals("1>>")) {
                    if (i + 1 < parts.length) {
                        stdoutOp = token;
                        String filename = parts[i + 1];
                        Path filePath = Path.of(filename);
                        if (!filePath.isAbsolute()) {
                            filePath = currentDirectory.resolve(filePath);
                        }
                        stdoutFile = filePath.normalize().toFile();
                        i++;
                    }
                } else if (token.equals("2>") || token.equals("2>>")) {
                    if (i + 1 < parts.length) {
                        stderrOp = token;
                        String filename = parts[i + 1];
                        Path filePath = Path.of(filename);
                        if (!filePath.isAbsolute()) {
                            filePath = currentDirectory.resolve(filePath);
                        }
                        stderrFile = filePath.normalize().toFile();
                        i++;
                    }
                } else {
                    finalStage.add(token);
                }
            }
            
            if (!finalStage.isEmpty()) {
                pipelineStages.add(finalStage);
            }
            
            // For backward compatibility, set commandParts to the first stage
            commandParts = pipelineStages.isEmpty() ? new ArrayList<>() : pipelineStages.get(0);
            boolean hasPipe = !pipeIndices.isEmpty();

            if (commandParts.isEmpty()) {
                continue;
            }

            boolean background = false;
            if (commandParts.get(commandParts.size() - 1).equals("&")) {
                background = true;
                commandParts.remove(commandParts.size() - 1);
            }

            if (commandParts.isEmpty()) {
                continue;
            }

            PrintStream originalOut = System.out;
            PrintStream originalErr = System.err;
            PrintStream fileOut = null;
            PrintStream fileErr = null;

            boolean redirectionSuccess = true;
            try {
                if (stdoutFile != null) {
                    File parent = stdoutFile.getParentFile();
                    if (parent != null) {
                        parent.mkdirs();
                    }
                    boolean append = stdoutOp.endsWith(">>");
                    fileOut = new PrintStream(new FileOutputStream(stdoutFile, append));
                    System.setOut(fileOut);
                }
                if (stderrFile != null) {
                    File parent = stderrFile.getParentFile();
                    if (parent != null) {
                        parent.mkdirs();
                    }
                    boolean append = stderrOp.endsWith(">>");
                    fileErr = new PrintStream(new FileOutputStream(stderrFile, append));
                    System.setErr(fileErr);
                }
            } catch (java.io.IOException e) {
                System.err.println(e.getMessage());
                redirectionSuccess = false;
            }

            if (!redirectionSuccess) {
                if (fileOut != null) {
                    fileOut.close();
                }
                if (fileErr != null) {
                    fileErr.close();
                }
                System.setOut(originalOut);
                System.setErr(originalErr);
                continue;
            }

            try {
                String commandName = commandParts.get(0);

                if (hasPipe) {
                    // Handle multi-stage pipeline
                    if (pipelineStages.size() < 2) {
                        System.out.println("syntax error near unexpected token `|'");
                        continue;
                    }

                    // Check if all stages have valid commands
                    boolean allValid = true;
                    List<Boolean> stageIsBuiltin = new ArrayList<>();
                    
                    for (List<String> stage : pipelineStages) {
                        if (stage.isEmpty()) {
                            allValid = false;
                            break;
                        }
                        String cmd = stage.get(0);
                        boolean isBuiltinCmd = isBuiltin(cmd);
                        stageIsBuiltin.add(isBuiltinCmd);
                        
                        if (!isBuiltinCmd) {
                            Path exe = findExecutable(cmd);
                            if (exe == null) {
                                System.out.println(cmd + ": command not found");
                                allValid = false;
                                break;
                            }
                        }
                    }

                    if (!allValid) {
                        continue;
                    }
                    
                    // Check if all stages are external commands
                    boolean allExternal = true;
                    for (Boolean isBuiltin : stageIsBuiltin) {
                        if (isBuiltin) {
                            allExternal = false;
                            break;
                        }
                    }

                    if (allExternal) {
                        // Use ProcessBuilder.startPipeline() for streaming
                        try {
                            List<ProcessBuilder> builders = new ArrayList<>();
                            
                            for (int i = 0; i < pipelineStages.size(); i++) {
                                List<String> stage = pipelineStages.get(i);
                                ProcessBuilder pb = new ProcessBuilder(stage);
                                pb.directory(currentDirectory.toFile());
                                
                                // Handle output redirection on last stage only
                                if (i == pipelineStages.size() - 1) {
                                    if (stdoutFile != null) {
                                        if (stdoutOp.endsWith(">>")) {
                                            pb.redirectOutput(ProcessBuilder.Redirect.appendTo(stdoutFile));
                                        } else {
                                            pb.redirectOutput(ProcessBuilder.Redirect.to(stdoutFile));
                                        }
                                    } else {
                                        pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                                    }
                                }
                                
                                pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                                builders.add(pb);
                            }
                            
                            // Start pipeline
                            List<Process> processes = ProcessBuilder.startPipeline(builders);
                            
                            // Wait for all processes to complete
                            for (Process p : processes) {
                                p.waitFor();
                            }
                        } catch (Exception e) {
                            System.err.println("Error executing pipeline: " + e.getMessage());
                        }
                    } else {
                        // At least one is a builtin, use buffering approach
                        try {
                            String pipeOutput = null;
                            
                            for (int i = 0; i < pipelineStages.size(); i++) {
                                List<String> stage = pipelineStages.get(i);
                                boolean isBuiltinCmd = stageIsBuiltin.get(i);
                                
                                if (isBuiltinCmd) {
                                    // Execute builtin and capture output
                                    pipeOutput = executeBuiltin(stage, System.out, System.err);
                                } else {
                                    ProcessBuilder pb = new ProcessBuilder(stage);
                                    pb.directory(currentDirectory.toFile());
                                    pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                                    
                                    if (i == pipelineStages.size() - 1) {
                                        // Last stage - handle output redirection
                                        if (stdoutFile != null) {
                                            if (stdoutOp.endsWith(">>")) {
                                                pb.redirectOutput(ProcessBuilder.Redirect.appendTo(stdoutFile));
                                            } else {
                                                pb.redirectOutput(ProcessBuilder.Redirect.to(stdoutFile));
                                            }
                                        } else {
                                            pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                                        }
                                    }
                                    
                                    Process process = pb.start();
                                    
                                    // If not the first stage, write previous output to stdin
                                    if (i > 0 && pipeOutput != null) {
                                        try (java.io.OutputStream out = process.getOutputStream()) {
                                            out.write(pipeOutput.getBytes());
                                            out.flush();
                                        }
                                    }
                                    
                                    // Capture output for next stage
                                    if (i < pipelineStages.size() - 1) {
                                        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
                                        try (java.io.InputStream in = process.getInputStream()) {
                                            byte[] buffer = new byte[4096];
                                            int bytesRead;
                                            while ((bytesRead = in.read(buffer)) != -1) {
                                                baos.write(buffer, 0, bytesRead);
                                            }
                                        }
                                        process.waitFor();
                                        pipeOutput = baos.toString();
                                    } else {
                                        process.waitFor();
                                    }
                                }
                            }
                            
                            // If last stage was builtin, output was already printed via System.out
                        } catch (Exception e) {
                            System.err.println("Error executing pipeline: " + e.getMessage());
                        }
                    }
                }

                else if (commandName.equals("exit")) {
                    break;
                }

                else if (commandName.equals("pwd")) {
                    System.out.println(currentDirectory);
                }

                else if (commandName.equals("cd")) {

                    if (commandParts.size() < 2) {
                        continue;
                    }

                    String directory = commandParts.get(1);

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

                else if (commandName.equals("echo")) {

                    StringBuilder output = new StringBuilder();

                    for (int i = 1; i < commandParts.size(); i++) {
                        if (i > 1) {
                            output.append(" ");
                        }
                        output.append(commandParts.get(i));
                    }

                    System.out.println(output);
                }

                else if (commandName.equals("complete")) {
                    if (commandParts.size() >= 3 && commandParts.get(1).equals("-p")) {
                        String cmd = commandParts.get(2);
                        if (commandCompletions.containsKey(cmd)) {
                            System.out.println("complete -C '" + commandCompletions.get(cmd) + "' " + cmd);
                        } else {
                            System.out.println("complete: " + cmd + ": no completion specification");
                        }
                    } else if (commandParts.size() >= 4 && commandParts.get(1).equals("-C")) {
                        String path = commandParts.get(2);
                        for (int idx = 3; idx < commandParts.size(); idx++) {
                            String cmd = commandParts.get(idx);
                            commandCompletions.put(cmd, path);
                        }
                    } else if (commandParts.size() >= 3 && commandParts.get(1).equals("-r")) {
                        for (int idx = 2; idx < commandParts.size(); idx++) {
                            commandCompletions.remove(commandParts.get(idx));
                        }
                    }
                }

                else if (commandName.equals("jobs")) {
                    // Separate jobs into alive and finished
                    List<BackgroundJob> aliveJobs = new ArrayList<>();
                    List<BackgroundJob> finishedJobs = new ArrayList<>();
                    
                    for (BackgroundJob job : backgroundJobs) {
                        if (job.process.isAlive()) {
                            aliveJobs.add(job);
                        } else {
                            finishedJobs.add(job);
                        }
                    }
                    
                    // Combine lists in order of job numbers for display
                    List<BackgroundJob> allJobs = new ArrayList<>();
                    allJobs.addAll(aliveJobs);
                    allJobs.addAll(finishedJobs);
                    
                    // Sort by job number to ensure correct display order
                    allJobs.sort((a, b) -> Integer.compare(a.number, b.number));
                    
                    if (!allJobs.isEmpty()) {
                        // Find highest and second-highest job numbers
                        int highestJobNum = -1;
                        int secondHighestJobNum = -1;
                        
                        for (BackgroundJob job : allJobs) {
                            if (job.number > highestJobNum) {
                                secondHighestJobNum = highestJobNum;
                                highestJobNum = job.number;
                            } else if (job.number > secondHighestJobNum) {
                                secondHighestJobNum = job.number;
                            }
                        }
                        
                        // Print each job with appropriate marker
                        for (BackgroundJob job : allJobs) {
                            char marker = ' ';
                            
                            if (job.number == highestJobNum) {
                                marker = '+';
                            } else if (job.number == secondHighestJobNum) {
                                marker = '-';
                            }
                            
                            String status;
                            String command = job.command;
                            if (job.process.isAlive()) {
                                status = String.format("%-24s", "Running");
                            } else {
                                status = String.format("%-24s", "Done");
                                // Remove trailing '&' from command for finished jobs
                                if (command.endsWith(" &")) {
                                    command = command.substring(0, command.length() - 2);
                                }
                            }
                            
                            System.out.println("[" + job.number + "]" + marker + "  " + status + command);
                        }
                    }
                    
                    // Remove finished jobs from the list after displaying them
                    backgroundJobs.removeAll(finishedJobs);
                }

                else if (commandName.equals("type")) {

                    if (commandParts.size() < 2) {
                        continue;
                    }

                    String command = commandParts.get(1);

                    if (command.equals("echo")
                            || command.equals("exit")
                            || command.equals("type")
                            || command.equals("pwd")
                            || command.equals("cd")
                            || command.equals("complete")
                            || command.equals("jobs")) {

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
                    Path executable = findExecutable(commandName);

                    if (executable != null) {

                        ProcessBuilder pb = new ProcessBuilder(commandParts);

                        pb.directory(currentDirectory.toFile());

                        pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
                        if (stdoutFile != null) {
                            if (stdoutOp.endsWith(">>")) {
                                pb.redirectOutput(ProcessBuilder.Redirect.appendTo(stdoutFile));
                            } else {
                                pb.redirectOutput(ProcessBuilder.Redirect.to(stdoutFile));
                            }
                        } else {
                            pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                        }

                        if (stderrFile != null) {
                            if (stderrOp.endsWith(">>")) {
                                pb.redirectError(ProcessBuilder.Redirect.appendTo(stderrFile));
                            } else {
                                pb.redirectError(ProcessBuilder.Redirect.to(stderrFile));
                            }
                        } else {
                            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                        }

                        Process process = pb.start();
                        if (background) {
                            int jobNumber = getNextJobNumber();
                            backgroundJobs.add(new BackgroundJob(
                                    jobNumber,
                                    process.pid(),
                                    input.trim(),
                                    process
                            ));
                            System.out.println("[" + jobNumber + "] " + process.pid());
                        } else {
                            process.waitFor();
                        }

                    } else {
                        System.out.println(commandName + ": command not found");
                    }
                }
            } finally {
                if (fileOut != null) {
                    fileOut.close();
                }
                if (fileErr != null) {
                    fileErr.close();
                }
                System.setOut(originalOut);
                System.setErr(originalErr);
            }
            }
        } finally {
            terminal.close();
        }
    }
}