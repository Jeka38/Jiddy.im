package eu.siacs.conversations.entities;

import androidx.annotation.Nullable;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Recognises code in a plain message body and guesses its language.
 *
 * <p>The client authors a code block as a {@code ```} fence (or XEP-0394 {@code <bcode/>}), but a
 * peer may simply paste a listing as text; such a body is rendered as a code card too. Nothing here
 * is authoritative: the language only labels the header, so a wrong guess is harmless — but a false
 * positive would wrap ordinary prose in a code card, which is why {@link #looksLikeCode} accepts a
 * body only on a decisive marker or on several independent structural signs at once.
 */
public final class CodeLanguage {

    private CodeLanguage() {
    }

    private static final int MIN_LENGTH = 12;
    private static final int MAX_LENGTH = 20_000;

    /**
     * Whether a body should be rendered as a code block. A message qualifies either through one
     * marker that cannot appear in prose (a shebang, {@code #include}, an HTML tag, a SQL/JSON
     * shape, a package manager command) or through at least three independent structural signs
     * (statements ending in {@code ;}, brace lines, assignments, operators, calls, indentation,
     * keywords) on more than one line.
     */
    public static boolean looksLikeCode(@Nullable final String body) {
        if (body == null) {
            return false;
        }
        final String text = body.trim();
        if (text.length() < MIN_LENGTH || text.length() > MAX_LENGTH) {
            return false;
        }
        // One long token (a URL, a hash, a single word) is not a listing.
        if (!text.contains("\n") && text.indexOf(' ') < 0) {
            return false;
        }
        if (hasDecisiveMarker(text)) {
            return true;
        }
        return text.contains("\n") && structuralSignals(text) >= 3;
    }

    /** A marker that plain prose essentially never contains. */
    private static boolean hasDecisiveMarker(final String text) {
        final String head = firstLine(text);
        final String lower = text.toLowerCase(Locale.ROOT);
        if (head.startsWith("#!")) {
            return true;
        }
        if (text.startsWith("<?php")
                || lower.startsWith("<!doctype html")
                || text.startsWith("<html")
                || lower.startsWith("<div")
                || lower.startsWith("<svg")) {
            return true;
        }
        if (text.startsWith("\\documentclass") || text.contains("\\begin{document}")) {
            return true;
        }
        if (containsAny(text, "cmake_minimum_required", "add_executable", "target_link_libraries",
                "add_definitions", "endif()", "endfunction()")) {
            return true;
        }
        if (containsAny(text, "#include", "#define", "#pragma once")) {
            return true;
        }
        if (containsAny(text, "println!(", "fn main()", "func main()", "package main",
                "fmt.Println", "public static void main", "System.out.", "fmt.Print")) {
            return true;
        }
        if (looksLikeSql(text) || looksLikeJson(text)) {
            return true;
        }
        // A line that opens a function/class definition is a listing, not prose.
        if (countMatchingLines(text, Pattern.compile(
                "^\\s*(def|func|function|fn|fun|class|struct|impl|interface|enum)\\s+\\w+")) >= 1) {
            return true;
        }
        return hasShellCommand(text);
    }

    /** The first tokens that mark a line as a shell command rather than a sentence about one. */
    private static final java.util.Set<String> COMMANDS = new java.util.HashSet<>(java.util.Arrays.asList(
            "sudo", "apt", "apt-get", "yum", "dnf", "pacman", "zypper", "systemctl", "service",
            "docker", "podman", "kubectl", "cmake", "git", "npm", "yarn", "pnpm", "pip",
            "pip3", "cargo", "mvn", "gradle", "curl", "wget", "ssh", "scp", "rsync",
            "chmod", "chown", "mkdir", "rmdir", "ln", "mount", "umount", "sed", "awk", "export",
            "source"));

    /**
     * A listing of shell commands. A single line must look unmistakably like a command (a flag or a
     * path after it); otherwise two command lines are needed. This keeps a sentence that starts with
     * or merely mentions a command out of the code card (and the ambiguous names such as {@code go},
     * {@code make} or {@code rm} are deliberately absent from {@link #COMMANDS}).
     */
    private static boolean hasShellCommand(final String text) {
        int commands = 0;
        for (final String line : text.split("\n", -1)) {
            final String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            final String stripped = trimmed.startsWith("$ ") || trimmed.startsWith("# ")
                    ? trimmed.substring(2).trim()
                    : trimmed;
            final int space = stripped.indexOf(' ');
            final String first = (space < 0 ? stripped : stripped.substring(0, space))
                    .toLowerCase(Locale.ROOT);
            if (!COMMANDS.contains(first)) {
                continue;
            }
            if (stripped.endsWith(".") || stripped.endsWith("?") || stripped.endsWith("!")
                    || stripped.endsWith("»") || stripped.endsWith("\"")) {
                continue;
            }
            commands++;
            // A flag or a path right after the command makes one line conclusive even when it is
            // alone (systemctl restart nginx, chmod +x /spam, wget -O /file URL).
            if (stripped.contains(" -") || stripped.contains("/")) {
                return true;
            }
        }
        return commands >= 2;
    }

    /** Independent structural hints, each counted once no matter how often it occurs. */
    private static int structuralSignals(final String text) {
        int signals = 0;
        if (countLinesEndingWith(text, ';') >= 1) {
            signals++;
        }
        if (countLinesEndingWith(text, '{') + countLinesEndingWith(text, '}') >= 1) {
            signals++;
        }
        if (countMatchingLines(text, Pattern.compile("^\\s*[A-Za-z_][\\w.\\[\\]]*\\s*=[^=]")) >= 2) {
            signals++;
        }
        if (containsAny(text, "=>", "->", "::", "!=", "&&", "||", "+=", "-=")) {
            signals++;
        }
        if (countMatchingLines(text, Pattern.compile("^\\s*[\\w.]+\\s*\\([^)]*\\)\\s*;?\\s*$")) >= 2) {
            signals++;
        }
        if (countMatchingLines(text, Pattern.compile("^(    |\\t)")) >= 2) {
            signals++;
        }
        if (countMatchingLines(text, Pattern.compile(
                "^\\s*(def|class|func|function|fun|fn|struct|impl|interface|enum|return|import|from|"
                        + "package|public|private|if|for|while|elif|else|try|catch|except)\\b")) >= 1) {
            signals++;
        }
        return signals;
    }

    @Nullable
    public static String detect(@Nullable final String code) {
        if (code == null || code.trim().isEmpty()) {
            return null;
        }
        final String text = code.trim();
        final String head = firstLine(text);
        final String lower = text.toLowerCase(Locale.ROOT);

        // Shebangs are the most reliable marker.
        if (head.startsWith("#!")) {
            if (head.contains("python")) {
                return "Python";
            }
            if (head.contains("bash") || head.contains("/sh") || head.contains("zsh")) {
                return "Bash";
            }
            if (head.contains("perl")) {
                return "Perl";
            }
            if (head.contains("ruby")) {
                return "Ruby";
            }
            if (head.contains("node")) {
                return "JavaScript";
            }
            return null;
        }
        if (text.startsWith("<?php")) {
            return "PHP";
        }
        if (lower.startsWith("<!doctype html") || text.startsWith("<html") || lower.startsWith("<div")) {
            return "HTML";
        }
        if (text.startsWith("\\documentclass") || text.contains("\\begin{document}")) {
            return "LaTeX";
        }
        if (containsAny(text, "cmake_minimum_required", "add_executable", "target_link_libraries",
                "add_definitions", "endif()", "endfunction()")) {
            return "CMake";
        }
        if (containsAny(text, "let mut ", "println!(", "fn main()", "impl ")) {
            return "Rust";
        }
        if (containsAny(text, "package main", "func main()", "fmt.Println", "fmt.Print")) {
            return "Go";
        }
        if (containsAny(text, "public static void main", "System.out.print", "import java.")) {
            return "Java";
        }
        if (containsAny(text, "#include", "#define", "#pragma once")) {
            return code.contains("std::") || code.contains("template<") || code.contains("iostream")
                    ? "C++"
                    : "C";
        }
        if (looksLikeSql(text)) {
            return "SQL";
        }
        if (looksLikeJson(text)) {
            return "JSON";
        }
        if (isFunctionDefinition(text)) {
            return "Python";
        }
        if (containsAny(text, "console.log", "=>", "const ", "let ", "function ", "export ")) {
            return code.contains(": string") || code.contains("interface ") ? "TypeScript" : "JavaScript";
        }
        if (containsAny(text, "sudo ", "apt-get", "systemctl", "export ", "$(")) {
            return "Bash";
        }
        if (hasShellCommand(text)) {
            return "Bash";
        }
        if (text.contains("$this") || text.contains("->")) {
            return "PHP";
        }
        return null;
    }

    private static boolean isFunctionDefinition(final String text) {
        return countMatchingLines(text, Pattern.compile("^\\s*(def|func|function|fun|fn)\\s+\\w+\\s*\\(")) >= 1
                || countMatchingLines(text, Pattern.compile("^\\s*(class|struct|impl|interface|enum)\\s+\\w+")) >= 1;
    }

    private static boolean looksLikeSql(final String text) {
        final String upper = text.toUpperCase(Locale.ROOT);
        return containsAny(upper, "SELECT ", "INSERT INTO", "CREATE TABLE", "UPDATE ", "DELETE FROM", "ALTER TABLE")
                && containsAny(upper, " FROM ", " INTO ", " TABLE ", " WHERE ", " SET ");
    }

    private static boolean looksLikeJson(final String text) {
        if (!text.startsWith("{") && !text.startsWith("[")) {
            return false;
        }
        return Pattern.compile("\"\\s*[\\w.-]+\\s*\"\\s*:").matcher(text).find();
    }

    private static int countLinesEndingWith(final String text, final char c) {
        int count = 0;
        for (final String line : text.split("\n", -1)) {
            final String trimmed = line.trim();
            if (!trimmed.isEmpty() && trimmed.charAt(trimmed.length() - 1) == c) {
                count++;
            }
        }
        return count;
    }

    private static int countMatchingLines(final String text, final Pattern pattern) {
        int count = 0;
        for (final String line : text.split("\n", -1)) {
            if (pattern.matcher(line).find()) {
                count++;
            }
        }
        return count;
    }

    private static boolean containsAny(final String text, final String... needles) {
        for (final String needle : needles) {
            if (text.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private static String firstLine(final String text) {
        final int newline = text.indexOf('\n');
        return newline < 0 ? text : text.substring(0, newline);
    }
}
