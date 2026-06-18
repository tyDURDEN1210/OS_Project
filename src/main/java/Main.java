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

    public static void main(String[] args) throws Exception {

        Scanner scanner = new Scanner(System.in);

        while (true) {
            System.out.print("$ ");

            String command = scanner.nextLine();

            if (command.equals("exit")) {
                break;
            }

            else if (command.startsWith("echo ")) {
                System.out.println(command.substring(5));
            }

            else if (command.equals("pwd")) {
                System.out.println(currentDirectory);
            }

            else if (command.startsWith("cd ")) {

                String path = command.substring(3);
                File targetDir;

                // Handle ~
                if (path.equals("~")) {
                    currentDirectory = System.getenv("HOME");
                    continue;
                }

                // Absolute path
                if (new File(path).isAbsolute()) {
                    targetDir = new File(path);
                }
                // Relative path
                else {
                    targetDir = new File(currentDirectory, path);
                }

                targetDir = targetDir.getCanonicalFile();

                if (targetDir.exists() && targetDir.isDirectory()) {
                    currentDirectory = targetDir.getAbsolutePath();
                } else {
                    System.out.println(
                            "cd: " + path + ": No such file or directory");
                }
            }

            else if (command.startsWith("type ")) {

                String cmd = command.substring(5);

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

                String[] parts = command.split(" ");
                String executable = findExecutable(parts[0]);

                if (executable != null) {

                    List<String> processCommand = new ArrayList<>();

                    processCommand.add(parts[0]);

                    for (int i = 1; i < parts.length; i++) {
                        processCommand.add(parts[i]);
                    }

                    ProcessBuilder pb = new ProcessBuilder(processCommand);

                    pb.directory(new File(currentDirectory));
                    pb.environment().put("PATH", System.getenv("PATH"));
                    pb.redirectErrorStream(true);

                    Process process = pb.start();

                    BufferedReader reader = new BufferedReader(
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