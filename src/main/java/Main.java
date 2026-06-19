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
        Process process; // Holds the main process (or the last process in a pipeline)

        Job(int jobNumber, long pid, String commandString, Process process) {
            this.jobNumber = jobNumber;
            this.pid = pid;
            this.commandString = commandString;
            this.status = "Running";
            this.process = process;
        }
    }

    private static List<Job> backgroundJobs = new ArrayList<>();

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

    // Process single command segments to handle individual command redirections
    private static ProcessBuilder createProcessBuilder(List<String> parts) throws Exception {
        String redirectOutFile = null;
        String redirectErrFile = null;
        boolean appendOut = false;
        boolean appendErr = false;
        int redirectIndex = -1;

        for (int i = 0; i < parts.size(); i++) {
            String token = parts.get(i);
            if (token.equals(">") || token.equals("1>")) {
                if (i + 1 < parts.size()) {
                    redirectOutFile = parts.get(i + 1);
                    appendOut = false;
                    redirectIndex = i;
                    break;
                }
            } else if (token.equals(">>") || token.equals("1>>")) {
                if (i + 1 < parts.size()) {
                    redirectOutFile = parts.get(i + 1);
                    appendOut = true;
                    redirectIndex = i;
                    break;
                }
            } else if (token.equals("2>")) {
                if (i + 1 < parts.size()) {
                    redirectErrFile = parts.get(i + 1);
                    appendErr = false;
                    redirectIndex = i;
                    break;
                }
            } else if (token.equals("2>>")) {
                if (i + 1 < parts.size()) {
                    redirectErrFile = parts.get(i + 1);
                    appendErr = true;
                    redirectIndex = i;
                    break;
                }
            }
        }

        List<String> cmdArgs = parts;
        if (redirectIndex != -1) {
            cmdArgs = new ArrayList<>(parts.subList(0, redirectIndex));
        }

        if (cmdArgs.isEmpty()) return null;

        String command = cmdArgs.get(0);
        String executable = findExecutable(command);
        if (executable == null) {
            System.err.println(command + ": command not found");
            return null;
        }

        ProcessBuilder pb = new ProcessBuilder(cmdArgs);
        pb.directory(new File(currentDirectory));
        pb.environment().put("PATH", System.getenv("PATH"));

        // Output Redirection config
        if (redirectOutFile != null) {
            File targetFile = new File(redirectOutFile);
            if (!targetFile.isAbsolute()) {
                targetFile = new File(currentDirectory, redirectOutFile);
            }
            if (targetFile.getParentFile() != null) {
                targetFile.getParentFile().mkdirs();
            }
            if (appendOut) {
                pb.redirectOutput(ProcessBuilder.Redirect.appendTo(targetFile));
            } else {
                pb.redirectOutput(targetFile);
            }
        } else {
            pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
        }

        // Error Redirection config
        if (redirectErrFile != null) {
            File targetFile = new File(redirectErrFile);
            if (!targetFile.isAbsolute()) {
                targetFile = new File(currentDirectory, redirectErrFile);
            }
            if (targetFile.getParentFile() != null) {
                targetFile.getParentFile().mkdirs();
            }
            if (appendErr) {
                pb.redirectError(ProcessBuilder.Redirect.appendTo(targetFile));
            } else {
                pb.redirectError(targetFile);
            }
        } else {
            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
        }

        return pb;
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

            // Check for background task global flag at the very end
            boolean runInBackground = false;
            if (parts.get(parts.size() - 1).equals("&")) {
                runInBackground = true;
                parts = new ArrayList<>(parts);
                parts.remove(parts.size() - 1);
            }

            if (parts.isEmpty()) {
                continue;
            }

            // --- PIPELINE DETECTION ---
            int pipeIndex = -1;
            for (int i = 0; i < parts.size(); i++) {
                if (parts.get(i).equals("|")) {
                    pipeIndex = i;
                    break;
                }
            }

            if (pipeIndex != -1) {
                List<String> leftParts = parts.subList(0, pipeIndex);
                List<String> rightParts = parts.subList(pipeIndex + 1, parts.size());

                ProcessBuilder pb1 = createProcessBuilder(leftParts);
                ProcessBuilder pb2 = createProcessBuilder(rightParts);

                if (pb1 == null || pb2 == null) {
                    continue;
                }

                // Pipelines require connecting the stdout of command 1 to stdin of command 2.
                // We clear individual INHERIT settings so the pipeline can route correctly.
                if (pb1.redirectOutput() == ProcessBuilder.Redirect.INHERIT) {
                    pb1.redirectOutput(ProcessBuilder.Redirect.PIPE);
                }
                if (pb2.redirectInput() == ProcessBuilder.Redirect.INHERIT) {
                    pb2.redirectInput(ProcessBuilder.Redirect.PIPE);
                }

                List<Process> processes = ProcessBuilder.startPipeline(Arrays.asList(pb1, pb2));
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
            // --------------------------

            // --- REGULAR (NON-PIPE) COMMAND FLOW ---
            // Extract the same redirection settings we always had for individual custom builtins
            String redirectOutFile = null;
            String redirectErrFile = null;
            boolean appendOut = false;
            boolean appendErr = false;
            int redirectIndex = -1;

            for (int i = 0; i < parts.size(); i++) {
                String token = parts.get(i);
                if (token.equals(">") || token.equals("1>")) {
                    if (i + 1 < parts.size()) {
                        redirectOutFile = parts.get(i + 1);
                        appendOut = false;
                        redirectIndex = i;
                        break;
                    }
                } else if (token.equals(">>") || token.equals("1>>")) {
                    if (i + 1 < parts.size()) {
                        redirectOutFile = parts.get(i + 1);
                        appendOut = true;
                        redirectIndex = i;
                        break;
                    }
                } else if (token.equals("2>")) {
                    if (i + 1 < parts.size()) {
                        redirectErrFile = parts.get(i + 1);
                        appendErr = false;
                        redirectIndex = i;
                        break;
                    }
                } else if (token.equals("2>>")) {
                    if (i + 1 < parts.size()) {
                        redirectErrFile = parts.get(i + 1);
                        appendErr = true;
                        redirectIndex = i;
                        break;
                    }
                }
            }

            List<String> cmdArgs = parts;
            if (redirectIndex != -1) {
                cmdArgs = new ArrayList<>(parts.subList(0, redirectIndex));
                
                if (redirectOutFile != null) {
                    File targetFile = new File(redirectOutFile);
                    if (!targetFile.isAbsolute()) {
                        targetFile = new File(currentDirectory, redirectOutFile);
                    }
                    if (targetFile.getParentFile() != null) {
                        targetFile.getParentFile().mkdirs();
                    }
                    PrintStream fileOut = new PrintStream(new FileOutputStream(targetFile, appendOut));
                    System.setOut(fileOut);
                }
                
                if (redirectErrFile != null) {
                    File targetFile = new File(redirectErrFile);
                    if (!targetFile.isAbsolute()) {
                        targetFile = new File(currentDirectory, redirectErrFile);
                    }
                    if (targetFile.getParentFile() != null) {
                        targetFile.getParentFile().mkdirs();
                    }
                    PrintStream fileErr = new PrintStream(new FileOutputStream(targetFile, appendErr));
                    System.setErr(fileErr);
                }
            }

            String command = cmdArgs.get(0);

            if (command.equals("exit")) {
                if (redirectOutFile != null) System.out.close();
                if (redirectErrFile != null) System.err.close();
                break;
            }

            else if (command.equals("echo")) {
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
                    if (i == size - 1) {
                        marker = "+";
                    } else if (i == size - 2) {
                        marker = "-";
                    }
                    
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
                if (cmdArgs.size() < 2) {
                    if (redirectOutFile != null) System.out.close();
                    if (redirectErrFile != null) System.err.close();
                    continue;
                }

                String path = cmdArgs.get(1);

                if (path.equals("~")) {
                    currentDirectory = System.getenv("HOME");
                    if (redirectOutFile != null) System.out.close();
                    if (redirectErrFile != null) System.err.close();
                    continue;
                }

                File targetDir;
                if (new File(path).isAbsolute()) {
                    targetDir = new File(path);
                } else {
                    targetDir = new File(currentDirectory, path);
                }

                targetDir = targetDir.getCanonicalFile();

                if (targetDir.exists() && targetDir.isDirectory()) {
                    currentDirectory = targetDir.getAbsolutePath();
                } else {
                    System.err.println("cd: " + path + ": No such file or directory");
                }
            }

            else if (command.equals("type")) {
                if (cmdArgs.size() < 2) {
                    if (redirectOutFile != null) System.out.close();
                    if (redirectErrFile != null) System.err.close();
                    continue;
                }

                String cmd = cmdArgs.get(1);

                if (cmd.equals("echo")
                        || cmd.equals("exit")
                        || cmd.equals("type")
                        || cmd.equals("pwd")
                        || cmd.equals("jobs")
                        || cmd.equals("cd")) {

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

            else {
                ProcessBuilder pb = createProcessBuilder(parts);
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

            if (redirectOutFile != null) {
                System.out.close();
            }
            if (redirectErrFile != null) {
                System.err.close();
            }
        }
    }
}