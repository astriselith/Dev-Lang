package com.lang.linker;

import static com.lang.linker.LinkingErrorCode.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.lang.ast.*;
import com.lang.symbol.*;
import com.lang.unit.CompilationUnit;
import com.lang.util.Diagnostic;
import com.lang.util.Positioned;

public class Linker implements DeclVisitor<Void> {
    private final SymbolTable table;
    private final CompilationUnit unit;

    private ClassSymbol currentClass;
    private CallableSymbol currentCallable;

    public Linker(SymbolTable table, CompilationUnit unit) {
        this.table = table;
        this.unit = unit;
    }

    public static void linkAll(SymbolTable table, List<CompilationUnit> units) {
        for (CompilationUnit unit : units)
            new Linker(table, unit).link();
    }

    public void link() {
        for (ClassDecl declaration : unit.getClasses())
            declaration.accept(this);
        for (FieldDecl declaration : unit.getFields())
            declaration.accept(this);
        for (MethodDecl declaration : unit.getMethods())
            declaration.accept(this);
        for (OperatorDecl declaration : unit.getOperators())
            declaration.accept(this);
    }

    @Override
    public Void visitClassDecl(ClassDecl declaration) {
        ClassSymbol symbol = declaration.symbol != null
                ? declaration.symbol.asClass()
                : null;
        if (symbol == null || symbol.node != declaration)
            return null;

        ClassSymbol previousClass = currentClass;
        currentClass = symbol;

        if (declaration.typeParameters != null)
            declaration.typeParameters.forEach(p -> p.accept(this));
        if (declaration.parameters != null)
            declaration.parameters.forEach(p -> p.accept(this));
        if (declaration.supers != null)
            declaration.supers.forEach(s -> s.accept(this));

        if (declaration.type != null) {
            Symbol type = resolveType(declaration.type);
            if (type != null)
                symbol.setType(type);
        }

        if (declaration.members != null)
            declaration.members.forEach(m -> m.accept(this));

        addImplicitAnySuper(symbol);

        currentClass = previousClass;
        return null;
    }

    @Override
    public Void visitTypeParameterDecl(TypeParameterDecl declaration) {
        TypeParameterSymbol parameter = declaration.symbol != null
                ? declaration.symbol.asTypeParameter()
                : null;
        if (parameter == null || declaration.bounds == null)
            return null;
        for (Typed boundType : declaration.bounds) {
            String name = boundType.getName();
            if (parameter.hasBound(name))
                continue;
            Symbol type = resolveType(boundType);
            if (type == null)
                continue;
            if (type.isTypeParameter()) {
                report(boundType, INVALID_TYPE_PARAMETER_BOUND.format(
                        type.getName(), parameter.getName()));
                continue;
            }
            parameter.addBound(type);
        }
        return null;
    }

    @Override
    public Void visitSuperDecl(SuperDecl declaration) {
        if (!(declaration.symbol instanceof SuperSymbol symbol))
            return null;
        Symbol type = resolveType(declaration.type);
        if (type == null)
            return null;
        if (!type.isClass() && !type.isParameterized()) {
            report(declaration, INVALID_SUPER_TYPE.format(
                    type.getName(), currentClass != null ? currentClass.getName() : "<unknown>"));
            return null;
        }
        symbol.setType(type);
        return null;
    }

    @Override
    public Void visitFieldDecl(FieldDecl declaration) {
        if (!(declaration.symbol instanceof FieldSymbol symbol)
                || symbol.node != declaration)
            return null;

        if (declaration.type != null) {
            Symbol type = resolveType(declaration.type);
            if (type != null)
                symbol.setType(type);
        } else if (declaration.value instanceof LiteralExpr literal) {
            String typeName = literal.getTypeName();
            Symbol type = typeName != null
                    ? resolveType(new RefTyped(new Identifier(typeName, literal.getPosition()),
                            literal.getPosition()))
                    : null;
            if (type != null)
                symbol.setType(type);
        } else if (declaration.value != null) { report(declaration.value, INVALID_INFERRED_VARIABLE_INITIALIZER.format(
                declaration.name.source)); }
        return null;
    }

    @Override
    public Void visitMethodDecl(MethodDecl declaration) {
        MethodSymbol function = declaration.symbol != null
                ? declaration.symbol.asMethod()
                : null;
        if (function == null || function.node != declaration)
            return null;
        linkCallable(declaration, function);
        return null;
    }

    @Override
    public Void visitOperatorDecl(OperatorDecl declaration) {
        OperatorSymbol operator = declaration.symbol != null
                ? declaration.symbol.asOperator()
                : null;
        if (operator == null || operator.node != declaration)
            return null;
        linkCallable(declaration, operator);
        return null;
    }

    private void linkCallable(CallableDecl declaration, CallableSymbol symbol) {
        CallableSymbol previous = currentCallable;
        currentCallable = symbol;

        if (declaration.typeParameters != null)
            declaration.typeParameters.forEach(p -> p.accept(this));
        if (declaration.parameters != null)
            declaration.parameters.forEach(p -> p.accept(this));

        if (declaration.type != null) {
            Symbol type = resolveType(declaration.type);
            if (type != null)
                symbol.setType(type);
        }

        currentCallable = previous;
    }

    @Override
    public Void visitParameterDecl(ParameterDecl declaration) {
        if (!(declaration.symbol instanceof ParameterSymbol parameter))
            return null;
        if (declaration.type == null)
            return null;
        Symbol type = resolveType(declaration.type);
        if (type != null)
            parameter.setType(type);
        return null;
    }

    private void addImplicitAnySuper(ClassSymbol symbol) {
        ClassSymbol any = table.getAny();
        if (any == null || symbol == any || symbol.hasSupers())
            return;
        SuperSymbol implicitSuper = new SuperSymbol(any.getName());
        implicitSuper.setType(any);
        symbol.addSuper(implicitSuper);
    }

    private Map<String, Symbol> substitutions() {
        Map<String, Symbol> substitutions = new LinkedHashMap<>();
        if (currentClass != null)
            substitutions.putAll(currentClass.getTypeParameters());
        if (currentCallable != null)
            substitutions.putAll(currentCallable.getTypeParameters());
        if (currentClass != null)
            substitutions.put("Self", currentClass);
        return substitutions;
    }

    private Symbol resolveType(Typed type) {
        return table.resolve(type, substitutions(), unresolved -> {
            String name = unresolved != null ? unresolved.getName() : "<unknown>";
            report(unresolved, UNRESOLVED_TYPE.format(name));
        });
    }

    private void report(Positioned node, String message) { unit.addDiagnostic(TAG, Diagnostic.error(
            node != null ? node.getPosition() : null, message)); }
}