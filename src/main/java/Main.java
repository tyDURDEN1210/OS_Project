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

        // Backslash escaping outside quotes
        if (!inSingleQuotes && !inDoubleQuotes && ch == '\\') {
            if (i + 1 < input.length()) {
                current.append(input.charAt(i + 1));
                i++;
            }
            continue;
        }

        if (ch == '\'' && !inDoubleQuotes) {
            inSingleQuotes = !inSingleQuotes;
            continue;
        }

        if (ch == '"' && !inSingleQuotes) {
            inDoubleQuotes = !inDoubleQuotes;
            continue;
        }

        if (Character.isWhitespace(ch)
                && !inSingleQuotes
                && !inDoubleQuotes) {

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

    return tokens;
}

    public static void main(String[] args) throws Exception {

        Scanner scanner = new Scanner(System.in);

        while (true) {
            System.out.print("$ ");

            String commandLine = scanner.nextLine();

            List<String> parts = parseCommand(commandLine);

            if (parts.isEmpty()) {
                continue;
            }

            String command = parts.get(0);

            if (command.equals("exit")) {
                break;
            }

            else if (command.equals("echo")) {

                for (int i = 1; i < parts.size(); i++) {
                    if (i > 1) {
                        System.out.print(" ");
                    }
                    System.out.print(parts.get(i));
                }

                System.out.println();
            }

            else if (command.equals("pwd")) {
                System.out.println(currentDirectory);
            }

            else if (command.equals("cd")) {

                if (parts.size() < 2) {
                    continue;
                }

                String path = parts.get(1);

                if (path.equals("~")) {
                    currentDirectory = System.getenv("HOME");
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
                    System.out.println(
                            "cd: " + path + ": No such file or directory"
                    );
                }
            }

            else if (command.equals("type")) {

                if (parts.size() < 2) {
                    continue;
                }

                String cmd = parts.get(1);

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

                    ProcessBuilder pb = new ProcessBuilder(parts);

                    pb.directory(new File(currentDirectory));
                    pb.environment().put("PATH", System.getenv("PATH"));
                    pb.redirectErrorStream(true);

                    Process process = pb.start();

                    BufferedReader reader =
                            new BufferedReader(
                                    new InputStreamReader(process.getInputStream()));

                    String line;

                    while ((line = reader.readLine()) != null) {
                        System.out.println(line);
                    }

                    process.waitFor();

                } else {
                    System.out.println(command + ": command not found");
                }
            }
        }

        scanner.close();
    }
}