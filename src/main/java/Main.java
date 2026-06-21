import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.jline.terminal.Attributes;
import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;
import org.jline.utils.NonBlockingReader;

public class Main {
    private static final List<int[]> jobList = new ArrayList<>(); // [jobNumber, pid]
    private static final List<String> jobCmds = new ArrayList<>();
    private static final List<Process> jobProcs = new ArrayList<>();

    private static int getNextJobNumber() {
        if (jobList.isEmpty()) return 1;
        int max = 0;
        for (int[] entry : jobList) max = Math.max(max, entry[0]);
        return max + 1;
    }
    private static List<String> runCompleterScript(String scriptPath, String commandName, String currentWord,
            String previousWord, String compLine, int compPoint) {
        List<String> candidates = new ArrayList<>();
        try {
            ProcessBuilder pb = new ProcessBuilder(scriptPath, commandName, currentWord, previousWord);
            pb.environment().put("COMP_LINE", compLine);
            pb.environment().put("COMP_POINT", String.valueOf(compPoint));
            Process process = pb.start();
            try (BufferedReader br = new BufferedReader(new java.io.InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) {
                    candidates.add(line);
                }
            }
            process.waitFor();
        } catch (Exception e) {
            // ignore
        }
        return candidates;
    }

    private static String findExecutable(String command) {
        String pathEnv = System.getenv("PATH");

        if (pathEnv == null) {
            return null;
        }

        String[] directories = pathEnv.split(Pattern.quote(File.pathSeparator));

        for (String dir : directories) {
            Path candidate = Paths.get(dir, command);

            if (Files.exists(candidate) &&
                    Files.isExecutable(candidate)) {
                return candidate.toString();
            }
        }

        return null;
    }

    public static void main(String[] args) throws Exception {
        java.util.logging.Logger.getLogger("org.jline").setLevel(java.util.logging.Level.OFF);
        String currentDir = Paths.get("").toAbsolutePath().toString();

        Set<String> builtins = Set.of("echo", "exit", "type", "pwd", "cd", "complete", "jobs");
        Map<String, String> completions = new HashMap<>();

        Terminal terminal = TerminalBuilder.builder().system(true).build();
        Attributes originalAttributes = terminal.enterRawMode();
        NonBlockingReader reader = terminal.reader();

        while (true) {
            // Reap finished background jobs and print Done notices
            for (int i = jobProcs.size() - 1; i >= 0; i--) {
                Process jp = jobProcs.get(i);
                if (!jp.isAlive()) {
                    String doneCmd = jobCmds.get(i).replaceFirst("\\s*&\\s*$", "");
                    System.out.println("[" + jobList.get(i)[0] + "]+  Done                 " + doneCmd);
                    jobProcs.remove(i);
                    jobList.remove(i);
                    jobCmds.remove(i);
                }
            }

            System.out.print("$ ");
            StringBuilder sb = new StringBuilder();
            int b;
            int tabCount = 0;
            while (true) {
                b = reader.read();
                if (b == -1) {
                    System.exit(0);
                }
                char c = (char) b;
                if (c == '\n' || c == '\r') {
                    System.out.println();
                    break;
                } else if (c == '\t') {
                    String current = sb.toString();
                    List<String> matches = new ArrayList<>();
                    boolean usedCompleter = false;

                    int lastSpaceIdx = current.lastIndexOf(' ');
                    String prefixToComplete;

                    if (lastSpaceIdx != -1) {
                        prefixToComplete = current.substring(lastSpaceIdx + 1);
                        String commandPart = current.substring(0, lastSpaceIdx).trim();
                        int firstSpace = commandPart.indexOf(' ');
                        String commandName = firstSpace == -1 ? commandPart : commandPart.substring(0, firstSpace);

                        if (completions.containsKey(commandName)) {
                            usedCompleter = true;
                            String scriptPath = completions.get(commandName);
                            int prevSpaceIdx = commandPart.lastIndexOf(' ');
                            String previousWord = "";
                            if (!prefixToComplete.isEmpty()) {
                                previousWord = prevSpaceIdx == -1 ? commandPart
                                        : commandPart.substring(prevSpaceIdx + 1);
                            }
                            for (String candidate : runCompleterScript(scriptPath, commandName, prefixToComplete,
                                    previousWord, current, current.getBytes(StandardCharsets.UTF_8).length)) {
                                if (candidate.startsWith(prefixToComplete)) {
                                    matches.add(candidate);
                                }
                            }
                        } else {
                            int lastSlash = prefixToComplete.lastIndexOf('/');
                            String dirPart;
                            String filePart;
                            if (lastSlash != -1) {
                                dirPart = prefixToComplete.substring(0, lastSlash + 1);
                                filePart = prefixToComplete.substring(lastSlash + 1);
                            } else {
                                dirPart = "";
                                filePart = prefixToComplete;
                            }
                            File searchDir = dirPart.isEmpty()
                                    ? new File(currentDir)
                                    : new File(currentDir, dirPart);
                            File[] files = searchDir.listFiles();
                            if (files != null) {
                                for (File f : files) {
                                    if (f.getName().startsWith(filePart)) {
                                        matches.add(dirPart + f.getName());
                                    }
                                }
                            }
                        }
                    } else {
                        prefixToComplete = current;
                        for (String builtin : builtins) {
                            if (builtin.startsWith(prefixToComplete)) {
                                matches.add(builtin);
                            }
                        }

                        String pathEnv = System.getenv("PATH");
                        if (pathEnv != null) {
                            Set<String> added = new HashSet<>(matches);
                            String[] dirs = pathEnv.split(Pattern.quote(File.pathSeparator));
                            for (String dir : dirs) {
                                File dirFile = new File(dir);
                                if (dirFile.exists() && dirFile.isDirectory()) {
                                    File[] files = dirFile.listFiles();
                                    if (files != null) {
                                        for (File f : files) {
                                            if (f.isFile() && f.canExecute()) {
                                                String name = f.getName();
                                                if (name.startsWith(prefixToComplete) && !added.contains(name)) {
                                                    matches.add(name);
                                                    added.add(name);
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (matches.size() == 1) {
                        String match = matches.get(0);
                        String suffix;
                        if (usedCompleter) {
                            suffix = " ";
                        } else {
                            File matchedFile = new File(currentDir, match);
                            suffix = matchedFile.isDirectory() ? "/" : " ";
                        }
                        String completion = match.substring(prefixToComplete.length()) + suffix;
                        sb.append(completion);
                        System.out.print(completion);
                        tabCount = 0;
                    } else if (matches.size() > 1) {
                        Collections.sort(matches);

                        // Compute LCP for all matches (applies to both completer and file completion)
                        String lcp = matches.get(0);
                        for (int i = 1; i < matches.size(); i++) {
                            String s = matches.get(i);
                            int j = 0;
                            while (j < lcp.length() && j < s.length() && lcp.charAt(j) == s.charAt(j)) {
                                j++;
                            }
                            lcp = lcp.substring(0, j);
                        }

                        boolean completed = false;
                        if (lcp.length() > prefixToComplete.length()) {
                            // LCP extends beyond what user typed — complete to LCP
                            String completion = lcp.substring(prefixToComplete.length());
                            sb.append(completion);
                            System.out.print(completion);
                            prefixToComplete = lcp;
                            completed = true;
                        }

                        if (completed) {
                            tabCount = 0;
                        } else {
                            tabCount++;
                            if (tabCount == 1) {
                                System.out.print("\007");
                            } else {
                                System.out.println();
                                if (usedCompleter) {
                                    System.out.println(String.join("  ", matches));
                                } else {
                                    List<String> displayMatches = new ArrayList<>();
                                    for (String m : matches) {
                                        File mf = new File(currentDir, m);
                                        displayMatches.add(mf.isDirectory() ? m + "/" : m);
                                    }
                                    System.out.println(String.join("  ", displayMatches));
                                }
                                System.out.print("$ " + sb.toString());
                                tabCount = 0;
                            }
                        }
                    } else {
                        System.out.print("\007");
                        tabCount = 0;
                    }
                } else if (c == 127 || c == '\b') {
                    if (sb.length() > 0) {
                        sb.deleteCharAt(sb.length() - 1);
                        System.out.print("\b \b");
                    }
                    tabCount = 0;
                } else if (c == 3) {
                    terminal.setAttributes(originalAttributes);
                    System.exit(0);
                } else if (c == 4 && sb.length() == 0) {
                    terminal.setAttributes(originalAttributes);
                    System.exit(0);
                } else {
                    sb.append(c);
                    System.out.print(c);
                    tabCount = 0;
                }
            }

            String input = sb.toString();

            List<String> partsList = new ArrayList<>();
            StringBuilder currentArg = new StringBuilder();
            boolean inSingleQuotes = false;
            boolean inDoubleQuotes = false;
            boolean inArg = false;

            for (int i = 0; i < input.length(); i++) {
                char c = input.charAt(i);
                if (c == '\\' && !inSingleQuotes && !inDoubleQuotes) {
                    if (i + 1 < input.length()) {
                        currentArg.append(input.charAt(i + 1));
                        i++;
                        inArg = true;
                    }
                } else if (c == '\\' && inDoubleQuotes) {
                    if (i + 1 < input.length()) {
                        char next = input.charAt(i + 1);
                        if (next == '"' || next == '\\' || next == '$' || next == '`') {
                            currentArg.append(next);
                            i++;
                            inArg = true;
                        } else {
                            currentArg.append(c);
                            inArg = true;
                        }
                    } else {
                        currentArg.append(c);
                        inArg = true;
                    }
                } else if (c == '\'' && !inDoubleQuotes) {
                    inSingleQuotes = !inSingleQuotes;
                    inArg = true;
                } else if (c == '"' && !inSingleQuotes) {
                    inDoubleQuotes = !inDoubleQuotes;
                    inArg = true;
                } else if (c == ' ' && !inSingleQuotes && !inDoubleQuotes) {
                    if (inArg) {
                        partsList.add(currentArg.toString());
                        currentArg.setLength(0);
                        inArg = false;
                    }
                } else {
                    currentArg.append(c);
                    inArg = true;
                }
            }
            if (inArg) {
                partsList.add(currentArg.toString());
            }

            String[] parts = partsList.toArray(new String[0]);

            if (parts.length == 0)
                continue;

            String outFile = null;
            String errFile = null;
            boolean appendOut = false;
            boolean appendErr = false;
            int redirectIndex = parts.length;
            for (int i = 0; i < parts.length; i++) {
                if (parts[i].equals(">") || parts[i].equals("1>")) {
                    if (redirectIndex == parts.length)
                        redirectIndex = i;
                    if (i + 1 < parts.length) {
                        outFile = parts[i + 1];
                        appendOut = false;
                    }
                } else if (parts[i].equals(">>") || parts[i].equals("1>>")) {
                    if (redirectIndex == parts.length)
                        redirectIndex = i;
                    if (i + 1 < parts.length) {
                        outFile = parts[i + 1];
                        appendOut = true;
                    }
                } else if (parts[i].equals("2>")) {
                    if (redirectIndex == parts.length)
                        redirectIndex = i;
                    if (i + 1 < parts.length) {
                        errFile = parts[i + 1];
                        appendErr = false;
                    }
                } else if (parts[i].equals("2>>")) {
                    if (redirectIndex == parts.length)
                        redirectIndex = i;
                    if (i + 1 < parts.length) {
                        errFile = parts[i + 1];
                        appendErr = true;
                    }
                }
            }

            if (redirectIndex != parts.length) {
                String[] newParts = new String[redirectIndex];
                System.arraycopy(parts, 0, newParts, 0, redirectIndex);
                parts = newParts;
            }

            if (parts.length == 0) continue;

            PrintStream out = System.out;
            boolean redirectBuiltin = false;
            if (outFile != null && builtins.contains(parts[0])) {
                try {
                    out = new PrintStream(new FileOutputStream(outFile, appendOut));
                    redirectBuiltin = true;
                } catch (Exception e) {
                    System.out.println("Error opening file");
                    continue;
                }
            }

            // ── Pipeline handling ──────────────────────────────────────────
            boolean hasPipe = false;
            for (String p : parts) { if (p.equals("|")) { hasPipe = true; break; } }

            if (hasPipe) {
                // Split parts into stages
                List<List<String>> stages = new ArrayList<>();
                List<String> stage = new ArrayList<>();
                for (String p : parts) {
                    if (p.equals("|")) {
                        if (!stage.isEmpty()) { stages.add(stage); stage = new ArrayList<>(); }
                    } else {
                        stage.add(p);
                    }
                }
                if (!stage.isEmpty()) stages.add(stage);

                if (stages.size() >= 2) {
                    List<String> lastStage = stages.get(stages.size() - 1);
                    String lastCmd = lastStage.isEmpty() ? "" : lastStage.get(0);
                    // Pure builtin = in builtins set but no external executable found
                    boolean lastIsBuiltin = builtins.contains(lastCmd) && findExecutable(lastCmd) == null;

                    if (lastIsBuiltin) {
                        // Run prior stages as external pipeline, discarding their final output
                        // (builtins don't read stdin, so we just need them to not block)
                        if (stages.size() > 1) {
                            List<List<String>> prior = stages.subList(0, stages.size() - 1);
                            List<ProcessBuilder> pbs = new ArrayList<>();
                            boolean ok = true;
                            for (List<String> s : prior) {
                                if (s.isEmpty() || findExecutable(s.get(0)) == null) { ok = false; break; }
                                ProcessBuilder pb = new ProcessBuilder(s);
                                pb.directory(new File(currentDir));
                                pb.environment().put("PATH", System.getenv("PATH"));
                                pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                                pbs.add(pb);
                            }
                            if (ok && !pbs.isEmpty()) {
                                pbs.get(0).redirectInput(ProcessBuilder.Redirect.INHERIT);
                                pbs.get(pbs.size() - 1).redirectOutput(ProcessBuilder.Redirect.DISCARD);
                                List<Process> procs = ProcessBuilder.startPipeline(pbs);
                                // Let prior stages finish (they drain quickly since output is discarded)
                                for (Process proc : procs) proc.waitFor();
                            }
                        }
                        // Execute the builtin last stage
                        String[] bp = lastStage.toArray(new String[0]);
                        if (lastCmd.equals("type") && bp.length > 1) {
                            String arg = bp[1];
                            if (builtins.contains(arg)) out.println(arg + " is a shell builtin");
                            else {
                                String exec = findExecutable(arg);
                                if (exec != null) out.println(arg + " is " + exec);
                                else out.println(arg + ": not found");
                            }
                        } else if (lastCmd.equals("echo")) {
                            out.println(String.join(" ", Arrays.copyOfRange(bp, 1, bp.length)));
                        } else if (lastCmd.equals("pwd")) {
                            out.println(currentDir);
                        } else if (lastCmd.equals("jobs")) {
                            for (int i = 0; i < jobProcs.size(); i++) {
                                boolean done = !jobProcs.get(i).isAlive();
                                String s2 = done ? "Done" : "Running";
                                String mk = (i == jobProcs.size() - 1) ? "+" : (i == jobProcs.size() - 2 ? "-" : " ");
                                String cm = done ? jobCmds.get(i).replaceFirst("\\s*&\\s*$", "") : jobCmds.get(i);
                                out.println("[" + jobList.get(i)[0] + "]" + mk + "  " + s2 + "                 " + cm);
                            }
                        }
                        // exit, cd etc. in pipelines are unusual — ignore here
                    } else {
                        // All-external pipeline
                        List<ProcessBuilder> builders = new ArrayList<>();
                        boolean pipeOk = true;
                        for (List<String> s : stages) {
                            if (s.isEmpty() || findExecutable(s.get(0)) == null) {
                                System.err.println(s.isEmpty() ? "pipeline: empty stage" : s.get(0) + ": command not found");
                                pipeOk = false; break;
                            }
                            ProcessBuilder pb = new ProcessBuilder(s);
                            pb.directory(new File(currentDir));
                            pb.environment().put("PATH", System.getenv("PATH"));
                            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                            builders.add(pb);
                        }
                        if (pipeOk) {
                            builders.get(0).redirectInput(ProcessBuilder.Redirect.INHERIT);
                            ProcessBuilder last = builders.get(builders.size() - 1);
                            if (outFile != null) {
                                File f = new File(outFile);
                                if (appendOut) last.redirectOutput(ProcessBuilder.Redirect.appendTo(f));
                                else          last.redirectOutput(ProcessBuilder.Redirect.to(f));
                            } else {
                                last.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                            }
                            List<Process> procs = ProcessBuilder.startPipeline(builders);
                            procs.get(procs.size() - 1).waitFor();
                            for (int i = 0; i < procs.size() - 1; i++) {
                                if (procs.get(i).isAlive()) procs.get(i).destroyForcibly();
                            }
                        }
                    }
                }
                continue;
            }
            // ── End pipeline handling ──────────────────────────────────────

            if (outFile != null) {

                File file = new File(outFile);
                if (file.getParentFile() != null && !file.getParentFile().exists()) {
                    file.getParentFile().mkdirs();
                }
            }
            if (errFile != null) {
                File file = new File(errFile);
                if (file.getParentFile() != null && !file.getParentFile().exists()) {
                    file.getParentFile().mkdirs();
                }
                try {
                    new FileOutputStream(file, appendErr).close();
                } catch (Exception e) {
                }
            }

            if (parts[0].equals("exit")) {
                System.exit(0);
            } else if (parts[0].equals("echo")) {
                out.println(String.join(" ", Arrays.copyOfRange(parts, 1, parts.length)));
            } else if (parts[0].equals("pwd")) {
                out.println(currentDir);
            } else if (parts[0].equals("cd")) {
                String target = parts[1];
                if (target.equals("~")) {
                    target = System.getenv("HOME");
                } else if (target.startsWith("~/")) {
                    target = System.getenv("HOME") + target.substring(1);
                }
                Path targetPath = Paths.get(currentDir).resolve(target).normalize();
                if (Files.exists(targetPath) && Files.isDirectory(targetPath)) {
                    currentDir = targetPath.normalize().toString();
                } else {
                    if (errFile != null) {
                        try (PrintStream errStream = new PrintStream(new FileOutputStream(errFile, true))) {
                            errStream.println("cd: " + target + ": No such file or directory");
                        } catch (Exception e) {
                        }
                    } else {
                        System.out.println("cd: " + target + ": No such file or directory");
                    }
                }
            } else if (parts[0].equals("type")) {
                String command = parts[1];

                if (builtins.contains(command)) {
                    out.println(command + " is a shell builtin");
                } else {
                    String executable = findExecutable(command);

                    if (executable != null) {
                        out.println(command + " is " + executable);
                    } else {
                        if (errFile != null) {
                            try (PrintStream errStream = new PrintStream(new FileOutputStream(errFile, true))) {
                                errStream.println(command + ": not found");
                            } catch (Exception e) {
                            }
                        } else {
                            System.out.println(command + ": not found");
                        }
                    }
                }
            } else if (parts[0].equals("complete")) {
                if (parts.length >= 4 && parts[1].equals("-C")) {
                    String scriptPath = parts[2];
                    String cmdName = parts[3];
                    completions.put(cmdName, scriptPath);
                } else if (parts.length >= 3 && parts[1].equals("-p")) {
                    String cmdName = parts[2];
                    if (completions.containsKey(cmdName)) {
                        System.out.println("complete -C '" + completions.get(cmdName) + "' " + cmdName);
                    } else {
                        System.out.println("complete: " + cmdName + ": no completion specification");
                    }
                } else if (parts.length >= 3 && parts[1].equals("-r")) {
                    String cmdName = parts[2];
                    completions.remove(cmdName); // no output on success; no-op if not registered
                }
            } else if (parts[0].equals("jobs")) {
                if (jobProcs.isEmpty()) {
                    // no output
                } else {
                    List<Integer> toRemove = new ArrayList<>();
                    for (int i = 0; i < jobProcs.size(); i++) {
                        Process jp = jobProcs.get(i);
                        boolean done = !jp.isAlive();
                        String status = done ? "Done" : "Running";
                        String marker = (i == jobProcs.size() - 1) ? "+" : (i == jobProcs.size() - 2 ? "-" : " ");
                        // 17 fixed spaces after status (Done=4+17=21, Running=7+17=24)
                        String cmd = done ? jobCmds.get(i).replaceFirst("\\s*&\\s*$", "") : jobCmds.get(i);
                        out.println("[" + jobList.get(i)[0] + "]" + marker + "  " + status + "                 " + cmd);
                        if (done) toRemove.add(i);
                    }
                    // Remove Done jobs in reverse order
                    for (int i = toRemove.size() - 1; i >= 0; i--) {
                        int idx = toRemove.get(i);
                        jobProcs.remove(idx);
                        jobList.remove(idx);
                        jobCmds.remove(idx);
                    }
                }
            } else {
                // Detect & strip trailing & token for background execution
                boolean runInBackground = parts.length > 0 && parts[parts.length - 1].equals("&");
                if (runInBackground) {
                    parts = Arrays.copyOfRange(parts, 0, parts.length - 1);
                }

                String executable = parts.length > 0 ? findExecutable(parts[0]) : null;

                if (executable != null) {

                    List<String> command = new ArrayList<>();

                    command.add(parts[0]); // program name, not full path

                    for (int i = 1; i < parts.length; i++) {
                        command.add(parts[i]);
                    }

                    try {
                        ProcessBuilder pb = new ProcessBuilder(command);
                        pb.directory(new File(currentDir));

                        // Make sure PATH is available so ProcessBuilder can find it
                        pb.environment().put("PATH", System.getenv("PATH"));

                        if (outFile != null) {
                            if (appendOut) {
                                pb.redirectOutput(ProcessBuilder.Redirect.appendTo(new File(outFile)));
                            } else {
                                pb.redirectOutput(new File(outFile));
                            }
                        } else {
                            pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                        }

                        if (errFile != null) {
                            if (appendErr) {
                                pb.redirectError(ProcessBuilder.Redirect.appendTo(new File(errFile)));
                            } else {
                                pb.redirectError(new File(errFile));
                            }
                        } else {
                            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                        }

                        pb.redirectInput(ProcessBuilder.Redirect.INHERIT);

                        // originalInput for job display (keep & suffix)
                        String originalInput = input.trim();

                        Process process = pb.start();
                        if (runInBackground) {
                            int jn = getNextJobNumber();
                            jobList.add(new int[]{jn, (int) process.pid()});
                            jobCmds.add(originalInput);
                            jobProcs.add(process);
                            System.out.println("[" + jn + "] " + process.pid());
                        } else {
                            process.waitFor();
                        }

                    } catch (Exception e) {
                        e.printStackTrace();
                    }

                } else {
                    if (errFile != null) {
                        try (PrintStream errStream = new PrintStream(new FileOutputStream(errFile, true))) {
                            errStream.println(parts[0] + ": command not found");
                        } catch (Exception e) {
                        }
                    } else {
                        System.out.println(parts[0] + ": command not found");
                    }
                }
            }

            if (redirectBuiltin) {
                out.close();
            }
        }
    }
}