import java.io.*;
import java.util.*;

public class Main {

    private static String currentDirectory = System.getProperty("user.dir");

    // Class to track background jobs
    private static class Job {
        int jobNumber;
        long pid;
        String commandString;
        String status;
        Process process;

        Job(int jobNumber, long pid, String commandString, Process process) {
            this.jobNumber = jobNumber;
            this.pid = pid;
            this.commandString = commandString;
            this.status = "Running";
            this.process = process;
        }
    }

    // Class to hold parsed command arguments and redirections
    private static class CommandInfo {
        List<String> args = new ArrayList<>();
        String redirectOutFile = null;
        String redirectErrFile = null;
        boolean appendOut = false;
        boolean appendErr = false;
    }

    private static List<Job> backgroundJobs = new ArrayList<>();

    private static boolean isBuiltin(String cmd) {
        return cmd.equals("echo") || cmd.equals("exit") || cmd.equals("type") || 
               cmd.equals("pwd") || cmd.equals("jobs") || cmd.equals("cd");
    }

    // Dynamically finds the smallest available job number starting from 1
    private static int getNextAvailableJobNumber() {
        Set<Integer> activeNumbers = new HashSet<>();
        for (Job job : backgroundJobs) {
            activeNumbers.add(job.jobNumber);
        }
        int candidate = 1;
        while (activeNumbers.contains(candidate)) {
            candidate++;
        }
        return candidate;
    }

    // Automatic reaping before each prompt (only displays Done jobs)
    private static void automaticReapBeforePrompt() {
        int size = backgroundJobs.size();
        List<Job> toRemove = new ArrayList<>();
        
        for (int i = 0; i < size; i++) {
            Job job = backgroundJobs.get(i);
            if (!job.process.isAlive()) {
                job.status = "Done";
            }
            
            if (job.status.equals("Done")) {
                String marker = " ";
                if (i == size - 1) {
                    marker = "+";
                } else if (i == size - 2) {
                    marker = "-";
                }
                
                String cmdStr = job.commandString;
                if (cmdStr.endsWith(" &")) {
                    cmdStr = cmdStr.substring(0, cmdStr.length() - 2);
                }
                
                System.out.printf("[%d]%s %-24s%s%n", job.jobNumber, marker, job.status, cmdStr);
                toRemove.add(job);
            }
        }
        backgroundJobs.removeAll(toRemove);
    }

    private static String findExecutable(String cmd) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null) return null;

        String[] paths = pathEnv.split(File.pathSeparator);

        for (String path : paths) {
            File file = new File(path, cmd);

            if (file.exists() && file.canExecute()) {
                return file.getAbsolutePath();
            }
        }

        return null;
    }

    private static List<String> parseCommand(String input) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();

        boolean inSingleQuotes = false;
        boolean inDoubleQuotes = false;

        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);

            if (inSingleQuotes) {
                if (ch == '\'') {
                    inSingleQuotes = false;
                } else {
                    current.append(ch);
                }
                continue;
            }

            if (inDoubleQuotes) {
                if (ch == '"') {
                    inDoubleQuotes = false;
                    continue;
                }

                if (ch == '\\') {
                    if (i + 1 < input.length()) {
                        char next = input.charAt(i + 1);
                        if (next == '"' || next == '\\') {
                            current.append(next);
                            i++;
                            continue;
                        }
                    }
                    current.append('\\');
                    continue;
                }

                current.append(ch);
                continue;
            }

            if (ch == '\\') {
                if (i + 1 < input.length()) {
                    current.append(input.charAt(i + 1));
                    i++;
                }
                continue;
            }

            if (ch == '\'') {
                inSingleQuotes = true;
                continue;
            }

            if (ch == '"') {
                inDoubleQuotes = true;
                continue;
            }

            if (Character.isWhitespace(ch)) {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
                continue;
            }

            current.append(ch);
        }

        if (current.length() > 0) {
            tokens.add(current.toString());
        }

        return tokens;
    }

    private static CommandInfo parseRedirections(List<String> parts) {
        CommandInfo info = new CommandInfo();
        info.args = parts;
        int redirectIndex = -1;

        for (int i = 0; i < parts.size(); i++) {
            String token = parts.get(i);
            if (token.equals(">") || token.equals("1>")) {
                if (i + 1 < parts.size()) {
                    info.redirectOutFile = parts.get(i + 1);
                    info.appendOut = false;
                    redirectIndex = i;
                    break;
                }
            } else if (token.equals(">>") || token.equals("1>>")) {
                if (i + 1 < parts.size()) {
                    info.redirectOutFile = parts.get(i + 1);
                    info.appendOut = true;
                    redirectIndex = i;
                    break;
                }
            } else if (token.equals("2>")) {
                if (i + 1 < parts.size()) {
                    info.redirectErrFile = parts.get(i + 1);
                    info.appendErr = false;
                    redirectIndex = i;
                    break;
                }
            } else if (token.equals("2>>")) {
                if (i + 1 < parts.size()) {
                    info.redirectErrFile = parts.get(i + 1);
                    info.appendErr = true;
                    redirectIndex = i;
                    break;
                }
            }
        }

        if (redirectIndex != -1) {
            info.args = new ArrayList<>(parts.subList(0, redirectIndex));
        }
        return info;
    }

    private static void applyLocalRedirections(CommandInfo info) throws Exception {
        if (info.redirectOutFile != null) {
            File targetFile = new File(info.redirectOutFile);
            if (!targetFile.isAbsolute()) targetFile = new File(currentDirectory, info.redirectOutFile);
            if (targetFile.getParentFile() != null) targetFile.getParentFile().mkdirs();
            System.setOut(new PrintStream(new FileOutputStream(targetFile, info.appendOut)));
        }
        if (info.redirectErrFile != null) {
            File targetFile = new File(info.redirectErrFile);
            if (!targetFile.isAbsolute()) targetFile = new File(currentDirectory, info.redirectErrFile);
            if (targetFile.getParentFile() != null) targetFile.getParentFile().mkdirs();
            System.setErr(new PrintStream(new FileOutputStream(targetFile, info.appendErr)));
        }
    }

    private static ProcessBuilder setupProcessBuilder(CommandInfo info) throws Exception {
        if (info.args.isEmpty()) return null;
        String command = info.args.get(0);
        String executable = findExecutable(command);
        if (executable == null) {
            System.err.println(command + ": command not found");
            return null;
        }
        ProcessBuilder pb = new ProcessBuilder(info.args);
        pb.directory(new File(currentDirectory));
        pb.environment().put("PATH", System.getenv("PATH"));
        
        if (info.redirectOutFile != null) {
            File targetFile = new File(info.redirectOutFile);
            if (!targetFile.isAbsolute()) targetFile = new File(currentDirectory, info.redirectOutFile);
            if (targetFile.getParentFile() != null) targetFile.getParentFile().mkdirs();
            if (info.appendOut) pb.redirectOutput(ProcessBuilder.Redirect.appendTo(targetFile));
            else pb.redirectOutput(targetFile);
        } else {
            pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
        }

        if (info.redirectErrFile != null) {
            File targetFile = new File(info.redirectErrFile);
            if (!targetFile.isAbsolute()) targetFile = new File(currentDirectory, info.redirectErrFile);
            if (targetFile.getParentFile() != null) targetFile.getParentFile().mkdirs();
            if (info.appendErr) pb.redirectError(ProcessBuilder.Redirect.appendTo(targetFile));
            else pb.redirectError(targetFile);
        } else {
            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
        }
        return pb;
    }

    private static void executeBuiltin(String command, List<String> cmdArgs) throws Exception {
        if (command.equals("echo")) {
            for (int i = 1; i < cmdArgs.size(); i++) {
                if (i > 1) {
                    System.out.print(" ");
                }
                System.out.print(cmdArgs.get(i));
            }
            System.out.println();
        }
        else if (command.equals("pwd")) {
            System.out.println(currentDirectory);
        }
        else if (command.equals("jobs")) {
            int size = backgroundJobs.size();
            List<Job> toRemove = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                Job job = backgroundJobs.get(i);
                if (!job.process.isAlive()) {
                    job.status = "Done";
                }
                String marker = " ";
                if (i == size - 1) marker = "+";
                else if (i == size - 2) marker = "-";
                
                String cmdStr = job.commandString;
                if (job.status.equals("Done") && cmdStr.endsWith(" &")) {
                    cmdStr = cmdStr.substring(0, cmdStr.length() - 2);
                }
                System.out.printf("[%d]%s %-24s%s%n", job.jobNumber, marker, job.status, cmdStr);
                if (job.status.equals("Done")) {
                    toRemove.add(job);
                }
            }
            backgroundJobs.removeAll(toRemove);
        }
        else if (command.equals("cd")) {
            if (cmdArgs.size() < 2) return;
            String path = cmdArgs.get(1);
            if (path.equals("~")) {
                currentDirectory = System.getenv("HOME");
                return;
            }
            File targetDir = new File(path).isAbsolute() ? new File(path) : new File(currentDirectory, path);
            targetDir = targetDir.getCanonicalFile();
            if (targetDir.exists() && targetDir.isDirectory()) {
                currentDirectory = targetDir.getAbsolutePath();
            } else {
                System.err.println("cd: " + path + ": No such file or directory");
            }
        }
        else if (command.equals("type")) {
            if (cmdArgs.size() < 2) return;
            String cmd = cmdArgs.get(1);
            if (isBuiltin(cmd)) {
                System.out.println(cmd + " is a shell builtin");
            } else {
                String executable = findExecutable(cmd);
                if (executable != null) {
                    System.out.println(cmd + " is " + executable);
                } else {
                    System.err.println(cmd + ": not found");
                }
            }
        }
    }

    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);

        PrintStream originalOut = System.out;
        PrintStream originalErr = System.err;

        while (true) {
            System.setOut(originalOut);
            System.setErr(originalErr);
            
            automaticReapBeforePrompt();
            System.out.print("$ ");

            if (!scanner.hasNextLine()) {
                break;
            }
            String commandLine = scanner.nextLine();
            List<String> parts = parseCommand(commandLine);

            if (parts.isEmpty()) {
                continue;
            }

            boolean runInBackground = false;
            if (parts.get(parts.size() - 1).equals("&")) {
                runInBackground = true;
                parts = new ArrayList<>(parts);
                parts.remove(parts.size() - 1);
            }

            if (parts.isEmpty()) {
                continue;
            }

            // --- MULTI-STAGE PIPELINE HANDLER BLOCK ---
            boolean containsPipe = false;
            for (String part : parts) {
                if (part.equals("|")) {
                    containsPipe = true;
                    break;
                }
            }

            if (containsPipe) {
                List<List<String>> pipelineStages = new ArrayList<>();
                List<String> currentStage = new ArrayList<>();
                
                for (String part : parts) {
                    if (part.equals("|")) {
                        if (!currentStage.isEmpty()) {
                            pipelineStages.add(currentStage);
                            currentStage = new ArrayList<>();
                        }
                    } else {
                        currentStage.add(part);
                    }
                }
                if (!currentStage.isEmpty()) {
                    pipelineStages.add(currentStage);
                }

                // If it's a simple 2-stage pipeline involving a builtin, use the special stream-routing selector
                if (pipelineStages.size() == 2 && (isBuiltin(pipelineStages.get(0).get(0)) || isBuiltin(pipelineStages.get(1).get(0)))) {
                    CommandInfo leftInfo = parseRedirections(pipelineStages.get(0));
                    CommandInfo rightInfo = parseRedirections(pipelineStages.get(1));

                    String leftCmd = leftInfo.args.get(0);
                    String rightCmd = rightInfo.args.get(0);

                    boolean leftBuiltin = isBuiltin(leftCmd);
                    boolean rightBuiltin = isBuiltin(rightCmd);

                    if (leftBuiltin && !rightBuiltin) {
                        ProcessBuilder pb2 = setupProcessBuilder(rightInfo);
                        if (pb2 != null) {
                            pb2.redirectInput(ProcessBuilder.Redirect.PIPE);
                            Process p2 = pb2.start();

                            PrintStream pipeOut = new PrintStream(p2.getOutputStream(), true);
                            System.setOut(pipeOut);
                            applyLocalRedirections(leftInfo);

                            executeBuiltin(leftCmd, leftInfo.args);

                            System.setOut(originalOut);
                            System.setErr(originalErr);
                            pipeOut.close();

                            if (runInBackground) {
                                int assignedJobNum = getNextAvailableJobNumber();
                                originalOut.println("[" + assignedJobNum + "] " + p2.pid());
                                backgroundJobs.add(new Job(assignedJobNum, p2.pid(), commandLine.trim(), p2));
                            } else {
                                p2.waitFor();
                            }
                        }
                    }
                    else if (!leftBuiltin && rightBuiltin) {
                        ProcessBuilder pb1 = setupProcessBuilder(leftInfo);
                        if (pb1 != null) {
                            pb1.redirectOutput(ProcessBuilder.Redirect.PIPE);
                            Process p1 = pb1.start();

                            InputStream p1Out = p1.getInputStream();
                            byte[] buffer = new byte[4096];
                            while (p1Out.read(buffer) != -1) { /* discard */ }

                            applyLocalRedirections(rightInfo);
                            executeBuiltin(rightCmd, rightInfo.args);

                            System.setOut(originalOut);
                            System.setErr(originalErr);

                            if (runInBackground) {
                                int assignedJobNum = getNextAvailableJobNumber();
                                originalOut.println("[" + assignedJobNum + "] " + p1.pid());
                                backgroundJobs.add(new Job(assignedJobNum, p1.pid(), commandLine.trim(), p1));
                            } else {
                                p1.waitFor();
                            }
                        }
                    } else {
                        ByteArrayOutputStream pipeStream = new ByteArrayOutputStream();
                        System.setOut(new PrintStream(pipeStream));
                        applyLocalRedirections(leftInfo);
                        executeBuiltin(leftCmd, leftInfo.args);

                        System.setOut(originalOut);
                        System.setErr(originalErr);

                        applyLocalRedirections(rightInfo);
                        executeBuiltin(rightCmd, rightInfo.args);

                        System.setOut(originalOut);
                        System.setErr(originalErr);
                    }
                    continue;
                }

                // Fall back to multi-stage pure-executable chaining pipeline
                List<ProcessBuilder> builders = new ArrayList<>();
                boolean errorInPipelineSetup = false;

                for (List<String> stage : pipelineStages) {
                    CommandInfo stageInfo = parseRedirections(stage);
                    ProcessBuilder pb = setupProcessBuilder(stageInfo);
                    if (pb == null) {
                        errorInPipelineSetup = true;
                        break;
                    }
                    builders.add(pb);
                }

                if (errorInPipelineSetup || builders.isEmpty()) {
                    continue;
                }

                for (int i = 0; i < builders.size(); i++) {
                    ProcessBuilder pb = builders.get(i);
                    if (i < builders.size() - 1) {
                        if (pb.redirectOutput() == ProcessBuilder.Redirect.INHERIT) {
                            pb.redirectOutput(ProcessBuilder.Redirect.PIPE);
                        }
                    }
                    if (i > 0) {
                        if (pb.redirectInput() == ProcessBuilder.Redirect.INHERIT) {
                            pb.redirectInput(ProcessBuilder.Redirect.PIPE);
                        }
                    }
                }

                List<Process> processes = ProcessBuilder.startPipeline(builders);
                Process lastProcess = processes.get(processes.size() - 1);

                if (runInBackground) {
                    int assignedJobNum = getNextAvailableJobNumber();
                    originalOut.println("[" + assignedJobNum + "] " + lastProcess.pid());
                    backgroundJobs.add(new Job(assignedJobNum, lastProcess.pid(), commandLine.trim(), lastProcess));
                } else {
                    for (Process p : processes) {
                        p.waitFor();
                    }
                }
                continue;
            }
            // ------------------------------------------

            // --- REGULAR (NON-PIPE) COMMAND FLOW ---
            CommandInfo info = parseRedirections(parts);
            String command = info.args.get(0);

            if (isBuiltin(command)) {
                if (command.equals("exit")) {
                    break;
                }
                applyLocalRedirections(info);
                executeBuiltin(command, info.args);
            } else {
                ProcessBuilder pb = setupProcessBuilder(info);
                if (pb != null) {
                    Process process = pb.start();
                    if (runInBackground) {
                        int assignedJobNum = getNextAvailableJobNumber();
                        originalOut.println("[" + assignedJobNum + "] " + process.pid());
                        backgroundJobs.add(new Job(assignedJobNum, process.pid(), commandLine.trim(), process));
                    } else {
                        process.waitFor();
                    }
                }
            }

            System.setOut(originalOut);
            System.setErr(originalErr);
        }
        scanner.close();
    }
}