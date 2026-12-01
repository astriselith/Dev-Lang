package com.lang.unit;

import com.lang.ast.ClassDecl;
import com.lang.ast.Comment;
import com.lang.ast.FieldDecl;
import com.lang.ast.MethodDecl;
import com.lang.ast.OperatorDecl;
import com.lang.util.Diagnostic;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class CompilationUnit {
    private final String filePath;

    private final List<Comment> comments = new ArrayList<>();
    private final List<ClassDecl> classes = new ArrayList<>();
    private final List<FieldDecl> fields = new ArrayList<>();
    private final List<MethodDecl> methods = new ArrayList<>();
    private final List<OperatorDecl> operators = new ArrayList<>();

    private final Map<String, List<Diagnostic>> diagnostics = new HashMap<>();

    public CompilationUnit(String filePath) { this.filePath = filePath; }

    public String getFilePath() { return filePath; }

    public void addComment(Comment comment) { if (comment != null) comments.add(comment); }

    public List<Comment> getComments() { return comments; }

    public void addClass(ClassDecl cls) { if (cls != null) classes.add(cls); }

    public List<ClassDecl> getClasses() { return classes; }

    public void addField(FieldDecl fld) { if (fld != null) fields.add(fld); }

    public List<FieldDecl> getFields() { return fields; }

    public void addMethod(MethodDecl mtd) { if (mtd != null) methods.add(mtd); }

    public List<MethodDecl> getMethods() { return methods; }

    public void addOperator(OperatorDecl opr) { if (opr != null) operators.add(opr); }

    public List<OperatorDecl> getOperators() { return operators; }

    public void addDiagnostic(String tag, Diagnostic diagnostic) {
        if (diagnostic == null) return;
        diagnostics.computeIfAbsent(tag, k -> new ArrayList<>()).add(diagnostic);
    }

    public List<Diagnostic> getDiagnostics(String tag) { return diagnostics.getOrDefault(tag, new ArrayList<>()); }

    public boolean hasDiagnostics(String tag, int severity) {
        return diagnostics.getOrDefault(tag, new ArrayList<>()).stream()
                .anyMatch(d -> d.getSeverity() <= severity);
    }

    @SuppressWarnings("null")
    public boolean hasDiagnostics(int severity) { return diagnostics.values().stream()
            .flatMap(List::stream)
            .anyMatch(d -> d.getSeverity() <= severity); }

    public Map<String, List<Diagnostic>> getDiagnostics() { return diagnostics; }

    public void printReport() { printReport(Diagnostic.INFO); }

    public void printReport(int level) {
        if (level <= 0)
            return;
        if (!hasDiagnostics(level)) {
            System.out.println("OK: " + filePath);
            return;
        }
        System.out.println("\n=== COMPILATION REPORT: " + filePath + " ===");
        for (Map.Entry<String, List<Diagnostic>> entry : diagnostics.entrySet()) {
            List<Diagnostic> list = entry.getValue().stream()
                    .filter(d -> d.getSeverity() <= level)
                    .toList();
            if (list.isEmpty())
                continue;
            System.out.printf("  [%s] %d diagnostic(s):%n", entry.getKey(), list.size());
            for (Diagnostic d : list)
                System.out.printf("      %s%n", d.format());
        }
    }

}