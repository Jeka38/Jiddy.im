package eu.siacs.conversations.entities;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Recognises code inside a plain message body and guesses its language.
 *
 * <p>The client authors a code block as a {@code ```} fence (or XEP-0394 {@code <bcode/>}), but a
 * peer may simply paste a listing as text — often with a line of prose around it. {@link
 * #codeRanges} therefore returns the <em>line ranges</em> that look like code, so only those lines
 * are drawn as a code card and the prose next to them stays ordinary text.
 *
 * <p>Nothing here is authoritative: the language only labels the card, so a wrong guess is harmless —
 * but a false positive would wrap prose in a code card, so a line has to carry a real code signal.
 * Cyrillic prose is inherently safe: the patterns below only match ASCII identifiers and keywords.
 */
public final class CodeLanguage {

    private CodeLanguage() {
    }

    private static final int MIN_RUN_LENGTH = 8;
    private static final int MAX_LENGTH = 20_000;

    /** A run of consecutive code lines, as {@code [startOffset, endOffset)} into the body. */
    public static final class Range {
        public final int start;
        public final int end;

        Range(final int start, final int end) {
            this.start = start;
            this.end = end;
        }
    }

    /**
     * The line ranges of a body that look like code. Empty when nothing does, in which case the body
     * is rendered as ordinary text.
     */
    @NonNull
    public static List<Range> codeRanges(@Nullable final String body) {
        final List<Range> ranges = new ArrayList<>();
        if (body == null) {
            return ranges;
        }
        // Never offset the scanning by trim(): the returned ranges are applied to the body the caller
        // passed in (Message.renderStyling sets spans on it), so leading whitespace or a leading
        // newline has to stay part of the coordinates. The old code scanned body.trim() and returned
        // its offsets, which shifted the card by the number of trimmed characters and dragged the
        // first characters of the code out of it (or into the prose) — the "extra characters appear
        // in the text" report.
        final String text = body;
        if (text.trim().length() < MIN_RUN_LENGTH || text.length() > MAX_LENGTH) {
            return ranges;
        }
        final String[] lines = text.split("\n", -1);
        final int[] lineStart = lineOffsets(text, lines);
        // The code part of each line (leading/trailing prose on the same line excluded), or null.
        final int[][] spans = new int[lines.length][];
        for (int k = 0; k < lines.length; k++) {
            spans[k] = codeSpan(lines[k]);
        }
        int i = 0;
        while (i < lines.length) {
            if (spans[i] == null) {
                i++;
                continue;
            }
            final int start = i;
            int lastCode = i;
            int j = i + 1;
            while (j < lines.length) {
                if (spans[j] != null) {
                    lastCode = j;
                    j++;
                } else if (isBlank(lines[j]) && j + 1 < lines.length && spans[j + 1] != null) {
                    // A blank line inside a listing keeps it together, but never extends the range.
                    j++;
                } else {
                    break;
                }
            }
            final int codeLines = lastCode - start + 1;
            // One line is only a listing on a decisive marker; otherwise a stray line that merely
            // looks code-ish (a single "return;" in a sentence) would become a card.
            if (codeLines >= 2 || hasDecisiveMarker(lines[start].substring(spans[start][0]))) {
                final int from = lineStart[start] + spans[start][0];
                final int to = lineStart[lastCode] + spans[lastCode][1];
                if (to > from && to - from >= MIN_RUN_LENGTH) {
                    ranges.add(new Range(from, to));
                }
            }
            i = j;
        }
        return ranges;
    }

    /**
     * The {@code [start, end)} columns of a line only when the line consists <em>solely</em> of code
     * (indentation and trailing spaces aside), otherwise {@code null}.
     *
     * <p>The card is drawn per line from the layout's left to its right edge (a
     * {@code LineBackgroundSpan} has no access to the span's own columns), so a line that mixes prose
     * and code — {@code "Тест public void f() {"} or {@code "} Тест"} — must stay ordinary text.
     * Otherwise the prose would be painted as part of the card.
     */
    @Nullable
    private static int[] codeSpan(@Nullable final String line) {
        if (line == null) {
            return null;
        }
        final String trimmed = line.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        // The indentation has to be measured on the raw line: trim() removes it, so the "indent plus
        // an operator" hint could never fire on a continuation line. Without it a line like
        // "    xmppConnectionService.getAccounts()," had only one weak hint and was rejected, which
        // split one listing into two cards with the code broken by a prose gap.
        final boolean indented = line.startsWith("    ") || line.startsWith("\t");
        int from = 0;
        if (!isAsciiCodeStart(trimmed.charAt(0))) {
            // A line that opens with prose and only then gives the code — "вап private void f() {",
            // which is how a pasted listing frequently arrives. Rejecting the whole line left the
            // method signature outside the card and made the listing look broken; instead start the
            // card where the code does. The remainder must be plain ASCII, so ordinary text that
            // merely contains a keyword ("Что если if этого") is still not code.
            from = codeStartInLine(trimmed);
            if (from <= 0 || !isAsciiOnly(trimmed.substring(from))) {
                return null;
            }
        }
        final String codePart = trimmed.substring(from);
        if (codePart.isEmpty() || !isAsciiCodeStart(codePart.charAt(0))) {
            return null;
        }
        if (!looksLikeCodeLine(codePart, indented)) {
            return null;
        }
        if (from == 0) {
            // A terminator at the end ("Qwerty final ListPreference listPreference;") qualifies the
            // whole line, which would drag the prose word in front of the code into the card. Cut a
            // leading run that holds no code punctuation: "Qwerty final …" becomes "final …", while a
            // line that really starts with code keeps index 0.
            from = codeStartInLine(trimmed);
        }
        final int start = line.indexOf(trimmed) + from;
        return new int[]{start, line.indexOf(trimmed) + trimmed.length()};
    }

    /** Whether the text holds no letters outside ASCII, i.e. it can be code rather than prose. */
    private static boolean isAsciiOnly(final String text) {
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            if (c >= 127 && Character.isLetter(c)) {
                return false;
            }
        }
        return true;
    }

    /**
     * The column inside {@code trimmed} where the code actually starts, {@code 0} when it starts at
     * the beginning. Only a leading prefix made of plain words is skipped; anything with code
     * punctuation in it means the line was already code from its first character.
     */
    private static int codeStartInLine(final String trimmed) {
        final Matcher keyword = CODE_KEYWORD.matcher(trimmed);
        while (keyword.find()) {
            final int at = keyword.start();
            if (at == 0) {
                return 0;
            }
            final String prefix = trimmed.substring(0, at);
            if (prefix.indexOf('=') < 0 && prefix.indexOf('(') < 0 && prefix.indexOf(')') < 0
                    && prefix.indexOf(';') < 0 && prefix.indexOf('{') < 0 && prefix.indexOf('}') < 0
                    && prefix.indexOf('.') < 0 && prefix.indexOf('[') < 0 && prefix.indexOf('<') < 0
                    && prefix.indexOf('"') < 0) {
                return at;
            }
            return 0;
        }
        return 0;
    }

    /** A keyword or modifier a statement effectively begins with. */    private static final Pattern CODE_KEYWORD = Pattern.compile(
            "\\b(public|private|protected|static|final|abstract|synchronized|void|int|long|float"
                    + "|double|char|short|byte|bool|boolean|String|var|let|const|def|func|function"
                    + "|class|struct|impl|interface|enum|typedef|if|elif|else|for|while|do|switch"
                    + "|case|try|catch|finally|return|import|from|package|module|use|new|this"
                    + "|super|null|None|True|False|#include|#define)\\b");

    /** A character that can begin a code line. */
    private static boolean isAsciiCodeStart(final char c) {
        return c < 128 && (Character.isLetterOrDigit(c) || c == '_' || c == '{' || c == '}'
                || c == '#' || c == '/' || c == '[' || c == '(' || c == '<' || c == '$' || c == '@');
    }

    /**
     * Whether the trimmed text of a code span reads as code: a preprocessor/HTML/CMake marker, a
     * shell command, a statement end, a brace line, an assignment, a call, a definition, or two
     * weaker hints at once.
     */
    private static boolean looksLikeCodeLine(final String trimmed, final boolean indented) {
        if (trimmed.isEmpty()) {
            return false;
        }
        final String lower = trimmed.toLowerCase(Locale.ROOT);
        if (hasDecisiveMarker(trimmed)) {
            return true;
        }
        // A standalone closing/opening bracket line.
        if (trimmed.equals("{") || trimmed.equals("}")
                || trimmed.equals("};") || trimmed.equals(");") || trimmed.equals("];")
                || trimmed.equals(")") || trimmed.equals("]")) {
            return true;
        }
        // A statement or a block opener.
        if (trimmed.endsWith(";") || trimmed.endsWith("{") || trimmed.endsWith("}")) {
            return true;
        }
        // An assignment (the left side must be an identifier, not a sentence).
        if (Pattern.compile("^[A-Za-z_][\\w.\\[\\]]*\\s*=[^=]").matcher(trimmed).find()) {
            return true;
        }
        // A call: name(...) with no space before the bracket, optionally terminated. The closing
        // bracket may be missing because the call continues on the next line
        // (`importOwnGifs.setOnPreferenceClickListener(` with its `)` several lines down) — such a
        // line is still code, and rejecting it split one listing into two cards with the first lines
        // left behind as prose. No space is allowed before the bracket, so prose like "Hello (world"
        // is not mistaken for a call.
        if (Pattern.compile("^[A-Za-z_][\\w.\\[\\]]*\\([^)]*;?\\s*$").matcher(trimmed).find()) {
            return true;
        }
        if (Pattern.compile("^[A-Za-z_][\\w.\\[\\]]*\\(.*\\)\\s*;?\\s*$").matcher(trimmed).find()) {
            return true;
        }
        // A function/class definition.
        if (Pattern.compile("^(def|func|function|fun|fn|class|struct|impl|interface|enum|typedef)\\b")
                .matcher(trimmed).find()) {
            return true;
        }
        // A line that starts with a known shell command and passes it an argument.
        if (startsShellCommand(trimmed)) {
            return true;
        }
        // An XML/HTML tag line (kept non-decisive: a lone </error> is a fragment, but a run of tag
        // lines is a listing).
        if (Pattern.compile("^</?[A-Za-z][\\w:-]*(\\s[^>]*)?/?>$").matcher(trimmed).find()) {
            return true;
        }
        // A line that starts with a control-flow or declaration keyword.
        if (Pattern.compile("^(return|import|from|package|module|use|public|private|protected|static|"
                + "final|void|var|let|const|if|elif|else|for|while|try|catch|except|switch|case|"
                + "do|end|fi|done|then|echo|print|printf|puts|select|insert|update|delete|create|drop)"
                + "\\b").matcher(lower).find()) {
            return true;
        }
        // Two weaker hints together. The indent comes from the raw line (see codeSpan); the terminator
        // note above applies only to the strong test, the range is still narrowed by codeSpan().
        int weak = 0;
        if (indented) {
            weak++;
        }
        if (containsAny(trimmed, "=>", "->", "::", "!=", "&&", "||", "+=", "-=", "==", "//", "/*")) {
            weak++;
        }
        if (trimmed.endsWith(",")) {
            weak++;
        }
        return weak >= 2;
    }

    /** A marker that plain prose essentially never contains (evaluated on one line). */
    private static boolean hasDecisiveMarker(final String text) {
        final String lower = text.toLowerCase(Locale.ROOT);
        if (text.startsWith("#!") || text.startsWith("<?php")
                || lower.startsWith("<!doctype") || lower.startsWith("<html") || lower.startsWith("<div")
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
        if (looksLikeSql(text) || looksLikeJsonLine(text)) {
            return true;
        }
        return hasShellCommand(text);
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
        // A typed declaration (int x = 5; void f(); struct S {) reads as C/C++.
        if (Pattern.compile("(?m)^\\s*(int|long|short|char|float|double|void|unsigned|bool|size_t)\\s+[\\w*]+\\s*[;=(\\[]")
                .matcher(text).find()) {
            return code.contains("std::") || code.contains("cout") || code.contains("cin")
                    ? "C++"
                    : "C";
        }
        if (looksLikeSql(text)) {
            return "SQL";
        }
        if (looksLikeJsonLine(text)) {
            return "JSON";
        }
        if (isFunctionDefinition(text)) {
            return "Python";
        }
        if (containsAny(text, "console.log", "=>", "const ", "let ", "function ", "export ")) {
            return code.contains(": string") || code.contains("interface ") ? "TypeScript" : "JavaScript";
        }
        if (hasShellCommand(text) || containsAny(text, "$(", "export ")) {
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
                && containsAny(upper, " FROM ", " INTO ", " TABLE ", " WHERE ", " SET ", " VALUES");
    }

    private static boolean looksLikeJsonLine(final String text) {
        final String trimmed = text.trim();
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
            return false;
        }
        return Pattern.compile("\"\\s*[\\w.-]+\\s*\"\\s*:").matcher(text).find()
                || trimmed.equals("{") || trimmed.equals("}") || trimmed.equals("[") || trimmed.equals("]");
    }

    /**
     * The first tokens that mark a line as a shell command rather than a sentence about one. Common
     * English words ({@code go}, {@code make}, {@code rm}, {@code cp}, {@code service}, {@code source},
     * {@code export}) are deliberately absent.
     */
    private static final java.util.Set<String> COMMANDS = new java.util.HashSet<>(java.util.Arrays.asList(
            "sudo", "apt", "apt-get", "yum", "dnf", "pacman", "zypper", "systemctl",
            "docker", "podman", "kubectl", "cmake", "git", "npm", "yarn", "pnpm", "pip",
            "pip3", "cargo", "mvn", "gradle", "curl", "wget", "ssh", "scp", "rsync",
            "chmod", "chown", "mkdir", "rmdir", "mount", "umount"));

    /**
     * A line that <em>starts</em> with a command and has a flag or a path, or two command lines.
     * The ambiguous English words ({@code go}, {@code make}, {@code rm}, {@code cp}) are deliberately
     * absent, and a sentence that merely mentions a command has a different first token.
     */
    private static boolean hasShellCommand(final String text) {
        int commands = 0;
        for (final String line : text.split("\n", -1)) {
            if (startsShellCommand(line)) {
                commands++;
            }
        }
        return commands >= 2;
    }

    /** One line that reads as a shell command (see {@link #hasShellCommand}). */
    private static boolean startsShellCommand(final String line) {
        final String trimmed = line.trim();
        if (trimmed.isEmpty()) {
            return false;
        }
        final String stripped = trimmed.startsWith("$ ") || trimmed.startsWith("# ")
                ? trimmed.substring(2).trim()
                : trimmed;
        final int space = stripped.indexOf(' ');
        final String first = (space < 0 ? stripped : stripped.substring(0, space))
                .toLowerCase(Locale.ROOT);
        if (!COMMANDS.contains(first)) {
            return false;
        }
        if (trimmed.endsWith(".") || trimmed.endsWith("?") || trimmed.endsWith("!")
                || trimmed.endsWith("»") || trimmed.endsWith("\"")) {
            return false;
        }
        // A flag or a path right after the command, or a command with arguments: systemctl restart
        // nginx, chmod +x /spam, sudo apt-get install cmake, cmake ... A lone "cmake" stays a word.
        if (trimmed.contains(" -") || trimmed.contains("/")) {
            return true;
        }
        final String[] tokens = stripped.split("\\s+");
        if (tokens.length < 2) {
            return false;
        }
        final String argument = tokens[1];
        return tokens.length >= 3
                || argument.startsWith("-")
                || argument.contains(".")
                || argument.contains("=");
    }

    private static boolean isBlank(final String line) {
        return line.trim().isEmpty();
    }

    /** The character offset each line starts at. */
    private static int[] lineOffsets(final String text, final String[] lines) {
        final int[] offsets = new int[lines.length];
        int offset = 0;
        for (int i = 0; i < lines.length; i++) {
            offsets[i] = offset;
            offset += lines[i].length() + 1;
        }
        return offsets;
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
