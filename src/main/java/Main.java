import java.io.*;
import java.util.*;

public class Main {

    private static String currentDirectory = System.getProperty("user.dir");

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

            // inside single quotes: everything literal
            if (inSingleQuotes) {
                if (ch == '\'') {
                    inSingleQuotes = false;
                } else {
                    current.append(ch);
                }
                continue;
            }

            // inside double quotes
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

            // outside quotes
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

    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);

        // Keep a reference to original standard out to reset it every loop iteration
        PrintStream originalOut = System.out;

        while (true) {
            // Ensure we reset to console output at the start of every prompt loop
            System.setOut(originalOut);
            System.out.print("$ ");

            String commandLine = scanner.nextLine();
            List<String> parts = parseCommand(commandLine);

            if (parts.isEmpty()) {
                continue;
            }

            // --- REDIRECTION LOGIC ---
            String redirectFile = null;
            int redirectIndex = -1;

            for (int i = 0; i < parts.size(); i++) {
                String token = parts.get(i);
                if (token.equals(">") || token.equals("1>")) {
                    if (i + 1 < parts.size()) {
                        redirectFile = parts.get(i + 1);
                        redirectIndex = i;
                        break;
                    }
                }
            }

            // If a redirect was found, separate the arguments from the redirection components
            List<String> cmdArgs = parts;
            if (redirectIndex != -1) {
                cmdArgs = new ArrayList<>(parts.subList(0, redirectIndex));
                
                // Prepare the file target path relative to current custom directory if not absolute
                File targetFile = new File(redirectFile);
                if (!targetFile.isAbsolute()) {
                    targetFile = new File(currentDirectory, redirectFile);
                }
                
                // For builtins, we temporarily redirect Java's System.out to this file stream
                PrintStream fileOut = new PrintStream(new FileOutputStream(targetFile, false)); // false = overwrite
                System.setOut(fileOut);
            }
            // -------------------------

            if (cmdArgs.isEmpty()) {
                if (redirectIndex != -1) System.out.close();
                continue;
            }

            String command = cmdArgs.get(0);

            if (command.equals("exit")) {
                if (redirectIndex != -1) System.out.close();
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

            else if (command.equals("cd")) {
                if (cmdArgs.size() < 2) {
                    if (redirectIndex != -1) System.out.close();
                    continue;
                }

                String path = cmdArgs.get(1);

                if (path.equals("~")) {
                    currentDirectory = System.getenv("HOME");
                    if (redirectIndex != -1) System.out.close();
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
                    System.out.println("cd: " + path + ": No such file or directory");
                }
            }

            else if (command.equals("type")) {
                if (cmdArgs.size() < 2) {
                    if (redirectIndex != -1) System.out.close();
                    continue;
                }

                String cmd = cmdArgs.get(1);

                if (cmd.equals("echo")
                        || cmd.equals("exit")
                        || cmd.equals("type")
                        || cmd.equals("pwd")
                        || cmd.equals("cd")) {

                    System.out.println(cmd + " is a shell builtin");

                } else {
                    String executable = findExecutable(cmd);
                    if (executable != null) {
                        System.out.println(cmd + " is " + executable);
                    } else {
                        System.out.println(cmd + ": not found");
                    }
                }
            }

            else {
                String executable = findExecutable(command);

                if (executable != null) {
                    ProcessBuilder pb = new ProcessBuilder(cmdArgs);
                    pb.directory(new File(currentDirectory));
                    pb.environment().put("PATH", System.getenv("PATH"));

                    // NOTE: Do not mix redirectErrorStream(true) anymore, 
                    // because standard errors must still dump to the terminal (System.err)
                    
                    if (redirectIndex != -1) {
                        File targetFile = new File(redirectFile);
                        if (!targetFile.isAbsolute()) {
                            targetFile = new File(currentDirectory, redirectFile);
                        }
                        pb.redirectOutput(targetFile);
                        pb.redirectError(ProcessBuilder.Redirect.INHERIT); 
                    } else {
                        pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                        pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                    }

                    Process process = pb.start();
                    process.waitFor();

                } else {
                    System.out.println(command + ": command not found");
                }
            }

            // Close the file output stream cleanly if opened
            if (redirectIndex != -1) {
                System.out.close();
            }
        }

        scanner.close();
    }
}