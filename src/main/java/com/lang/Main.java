package com.lang;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.lang.analyzer.Analyzer;
import com.lang.lexer.Lexer;
import com.lang.linker.Linker;
import com.lang.interpreter.Interpreter;
import com.lang.parser.Parser;
import com.lang.register.Register;
import com.lang.source.Source;
import com.lang.symbol.SymbolTable;
import com.lang.unit.CompilationUnit;
import com.lang.util.Diagnostic;
import com.lang.util.Position;

public class Main {

    private static final int CONTEXT_LINES = 3;

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            runInteractive();
        } else {
            String command = args[0];
            String[] arguments = Arrays.copyOfRange(args, 1, args.length);
            dispatch(command, arguments);
        }
    }

    private static void runInteractive() {
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));

        while (true) {
            try {
                System.out.print("> ");
                String line = reader.readLine();
                if (line == null)
                    break;

                line = line.trim();
                if (line.isEmpty())
                    continue;

                String[] tokens = line.split("\\s+");
                String command = tokens[0];
                String[] arguments = Arrays.copyOfRange(tokens, 1, tokens.length);

                if (!dispatch(command, arguments))
                    break;
            } catch (Exception e) {
                System.err.println("Erro: " + e.getMessage());
                e.printStackTrace();
            }
        }
    }

    private static boolean dispatch(String command, String[] arguments) {
        if (command.equals("exit"))
            return false;

        if (command.equals("help")) {
            printHelp();
            return true;
        }

        if (command.equals("file")) {
            handleFileCommand(arguments);
            return true;
        }

        if (command.equals("run")) {
            handleRunCommand(arguments);
            return true;
        }

        System.err.println("Comando inválido. Use 'help'");
        return true;
    }

    private static void printHelp() {
        System.out.println();
        System.out.println("  file <arquivo1.lang> [<arquivo2.lang> ...] [--stub <arquivo.lang>]");
        System.out.println("      Analisa arquivos e mostra diagnósticos");
        System.out.println("      --stub <arquivo.lang> declarações externas disponíveis durante a análise");
        System.out.println();
        System.out.println("  run <arquivo1.lang> [<arquivo2.lang> ...] [--stub <arquivo.lang>] [--entry <nome>]");
        System.out.println("      Analisa e executa o entry point (main por padrão)");
        System.out.println();
        System.out.println("  help  - Mostra esta ajuda");
        System.out.println("  exit  - Sai do programa");
        System.out.println();
    }

    private static void handleFileCommand(String[] arguments) {
        if (arguments.length == 0) {
            System.err.println("Especifique pelo menos um arquivo");
            return;
        }

        CompilationUnit stub = null;
        List<CompilationUnit> units = new ArrayList<>();

        Iterator<String> fileIterator = Arrays.asList(arguments).iterator();
        while (fileIterator.hasNext()) {
            String argument = fileIterator.next();

            if (argument.equals("--stub")) {
                if (!fileIterator.hasNext()) {
                    System.err.println("--stub requer um arquivo");
                    return;
                }
                Path stubPath = Paths.get(fileIterator.next());
                if (!Files.exists(stubPath)) {
                    System.err.println("Arquivo de símbolos não encontrado: " + stubPath);
                    return;
                }
                if (stub != null) {
                    System.err.println("--stub especificado mais de uma vez");
                    return;
                }
                stub = new CompilationUnit(stubPath.toString());
                continue;
            }

            Path path = Paths.get(argument);
            if (!Files.exists(path)) {
                System.err.println("Arquivo não encontrado: " + path);
                continue;
            }
            units.add(new CompilationUnit(path.toString()));
        }

        if (units.isEmpty()) {
            System.err.println("Nenhum arquivo válido para analisar");
            return;
        }

        processFiles(units, stub);
    }

    private static void handleRunCommand(String[] arguments) {
        if (arguments.length == 0) {
            System.err.println("Especifique pelo menos um arquivo");
            return;
        }

        CompilationUnit stub = null;
        List<CompilationUnit> units = new ArrayList<>();
        String entryPoint = "main";

        for (int i = 0; i < arguments.length; i++) {
            String argument = arguments[i];
            if (argument.equals("--stub")) {
                if (++i >= arguments.length) {
                    System.err.println("--stub requer um arquivo");
                    return;
                }
                if (stub != null) {
                    System.err.println("--stub especificado mais de uma vez");
                    return;
                }
                Path path = Paths.get(arguments[i]);
                if (!Files.exists(path)) {
                    System.err.println("Arquivo de símbolos não encontrado: " + path);
                    return;
                }
                stub = new CompilationUnit(path.toString());
            } else if (argument.equals("--entry")) {
                if (++i >= arguments.length) {
                    System.err.println("--entry requer um nome");
                    return;
                }
                entryPoint = arguments[i];
            } else {
                Path path = Paths.get(argument);
                if (!Files.exists(path)) {
                    System.err.println("Arquivo não encontrado: " + path);
                    return;
                }
                units.add(new CompilationUnit(path.toString()));
            }
        }

        if (units.isEmpty()) {
            System.err.println("Nenhum arquivo válido para executar");
            return;
        }

        boolean validStub = stub == null || parse(stub);
        List<CompilationUnit> validUnits = new ArrayList<>();
        for (CompilationUnit unit : units) {
            if (parse(unit))
                validUnits.add(unit);
        }
        if (!validStub || validUnits.size() != units.size()) {
            processFiles(units, stub);
            return;
        }

        SymbolTable table = new SymbolTable();
        List<CompilationUnit> all = new ArrayList<>();
        if (stub != null)
            all.add(stub);
        all.addAll(validUnits);

        for (CompilationUnit unit : all)
            new Register(table, unit).register();
        for (CompilationUnit unit : all)
            new Linker(table, unit).link();
        for (CompilationUnit unit : validUnits)
            new Analyzer(table, unit).analyze();

        Map<String, List<Diagnostic>> grouped = new LinkedHashMap<>();
        for (CompilationUnit unit : units)
            grouped.computeIfAbsent(unit.getFilePath(), k -> new ArrayList<>())
                    .addAll(flatten(unit.getDiagnostics()));
        if (stub != null)
            grouped.computeIfAbsent(stub.getFilePath(), k -> new ArrayList<>())
                    .addAll(flatten(stub.getDiagnostics()));

        String stubPath = stub != null ? stub.getFilePath() : null;
        boolean hasErrors = false;
        for (Map.Entry<String, List<Diagnostic>> e : grouped.entrySet()) {
            int minSeverity = e.getKey().equals(stubPath) ? Diagnostic.ERROR : Diagnostic.HINT;
            printReport(e.getKey(), e.getValue(), minSeverity);
            hasErrors |= e.getValue().stream().anyMatch(Diagnostic::isError);
        }
        if (hasErrors) {
            System.err.println("Execução cancelada: existem erros de compilação.");
            return;
        }

        try {
            Object result = new Interpreter(validUnits).execute(entryPoint);
            if (result != null)
                System.out.println("Result: " + result);
        } catch (RuntimeException e) {
            System.err.println("Erro em runtime: " + e.getMessage());
        }
    }

    private static void processFiles(List<CompilationUnit> units, CompilationUnit stub) {
        boolean validStub = stub != null && parse(stub);
        List<CompilationUnit> validUnits = new ArrayList<>();
        for (CompilationUnit unit : units) {
            if (parse(unit))
                validUnits.add(unit);
        }

        SymbolTable table = new SymbolTable();

        List<CompilationUnit> all = new ArrayList<>();
        if (validStub)
            all.add(stub);
        all.addAll(validUnits);

        for (CompilationUnit unit : all)
            new Register(table, unit).register();
        for (CompilationUnit unit : all)
            new Linker(table, unit).link();
        for (CompilationUnit unit : validUnits)
            new Analyzer(table, unit).analyze();

        Map<String, List<Diagnostic>> grouped = new LinkedHashMap<>();
        for (CompilationUnit unit : units)
            grouped.computeIfAbsent(unit.getFilePath(), k -> new ArrayList<>())
                    .addAll(flatten(unit.getDiagnostics()));

        if (stub != null)
            grouped.computeIfAbsent(stub.getFilePath(), k -> new ArrayList<>())
                    .addAll(flatten(stub.getDiagnostics()));

        String stubPath = stub != null ? stub.getFilePath() : null;

        for (Map.Entry<String, List<Diagnostic>> e : grouped.entrySet()) {
            int minSeverity = e.getKey().equals(stubPath) ? Diagnostic.ERROR : Diagnostic.HINT;
            printReport(e.getKey(), e.getValue(), minSeverity);
        }
    }

    private static List<Diagnostic> flatten(Map<String, List<Diagnostic>> map) {
        List<Diagnostic> out = new ArrayList<>();
        if (map == null)
            return out;
        for (List<Diagnostic> list : map.values()) {
            if (list != null)
                out.addAll(list);
        }
        return out;
    }

    private static boolean parse(CompilationUnit unit) {
        try {
            Path path = Paths.get(unit.getFilePath());
            Source source = Source.fromFile(path, unit);
            Lexer lexer = new Lexer(source, unit);
            Parser parser = new Parser(lexer, unit);
            parser.parse();
            return true;
        } catch (Exception e) {
            unit.addDiagnostic("PARSER", Diagnostic.error(null,
                    "Erro ao processar " + unit.getFilePath() + ": " + e.getMessage()));
            return false;
        }
    }

    private static void printReport(String filePath, List<Diagnostic> diagnostics, int minSeverity) {
        List<Diagnostic> shown = new ArrayList<>();
        int minLine = Integer.MAX_VALUE;
        int maxLine = 0;

        for (Diagnostic d : diagnostics) {
            if (d.getSeverity() > minSeverity)
                continue;
            shown.add(d);
            Position p = d.getPosition();
            if (p != null && p != Position.UNKNOWN && p.getFirstLineCount() >= 0) {
                minLine = Math.min(minLine, p.getFirstLineCount());
                maxLine = Math.max(maxLine, p.getLastLineCount());
            }
        }
        if (shown.isEmpty())
            return;

        int readFrom = Math.max(1, minLine - CONTEXT_LINES);
        int readTo = maxLine + CONTEXT_LINES;
        String[] lines = (maxLine > 0) ? readLines(filePath, readFrom, readTo) : null;

        for (Diagnostic d : shown) {
            Position p = d.getPosition();

            System.out.print(filePath);
            System.out.print(" : ");
            System.out.println(d.format());

            if (lines != null && p != null && p != Position.UNKNOWN && p.getFirstLineCount() >= 0
                    && p.getFirstLineCount() >= readFrom
                    && p.getLastLineCount() <= readTo) {
                printSourceWithCaret(lines, readFrom, readTo, p);
            }
            System.out.println();
        }
    }

    private static void printSourceWithCaret(String[] lines, int readFrom, int readTo, Position p) {
        int first = p.getFirstLineCount();
        int last = p.getLastLineCount();

        int ctxFrom = Math.max(readFrom, first - CONTEXT_LINES);
        int ctxTo = Math.min(readTo, last + CONTEXT_LINES);

        for (int ln = ctxFrom; ln <= ctxTo; ln++) {
            String src = lines[ln - readFrom];
            if (src == null)
                continue;
            System.out.println(src);

            int col = -1, len = 0;
            if (ln == first) {
                col = p.getColumnStart() + 1;
                len = (first == last)
                        ? Math.max(1, p.getColumnEnd() - p.getColumnStart())
                        : Math.max(1, src.length() - p.getColumnStart());
            } else if (ln == last) {
                col = 1;
                len = Math.max(1, p.getColumnEnd() + 1);
            } else if (ln > first && ln < last) {
                col = 1;
                len = Math.max(1, src.length());
            }

            if (col >= 0)
                printCaret(col, len);
        }
    }

    private static void printCaret(int col1Based, int len) {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i < col1Based; i++)
            sb.append(' ');
        for (int i = 0; i < Math.max(1, len); i++)
            sb.append('^');
        System.out.println(sb);
    }

    private static String[] readLines(String path, int fromLine, int toLine) {
        int count = toLine - fromLine + 1;
        String[] out = new String[count];
        try (BufferedReader br = Files.newBufferedReader(Paths.get(path))) {
            String line;
            int n = 0;
            while ((line = br.readLine()) != null) {
                n++;
                if (n < fromLine)
                    continue;
                if (n > toLine)
                    break;
                out[n - fromLine] = line;
            }
        } catch (IOException e) {
            return null;
        }
        return out;
    }
}