package com.lang.analyzer;

import static com.lang.analyzer.AnalyzingErrorCode.*;

import java.util.LinkedHashMap;
import java.util.Map;

import com.lang.ast.*;
import com.lang.symbol.*;
import com.lang.unit.CompilationUnit;
import com.lang.util.Diagnostic;
import com.lang.util.Positioned;

public class Analyzer implements ExprVisitor<Symbol>, StmtVisitor<Void>, DeclVisitor<Void> {

    private final SymbolTable table;
    private final CompilationUnit unit;

    private ClassSymbol currentClass;
    private CallableSymbol currentCallable;
    private SymbolScope scope;

    private int loopDepth = 0;

    public Analyzer(SymbolTable table, CompilationUnit unit) {
        this.table = table;
        this.unit = unit;
        this.scope = new SymbolScope("<global>");
    }

    public void analyze() {
        for (ClassDecl declaration : unit.getClasses())
            declaration.accept(this);
    }

    @SuppressWarnings("unused")
    private boolean ok(Node node) {
        return node != null && node.isComplete();
    }

    private Symbol expr(Expr e) {
        if (e == null)
            return null;
        return e.accept(this);
    }

    private void stmt(Stmt s) {
        if (s != null)
            s.accept(this);
    }

    private void report(Positioned node, String message) {
        unit.addDiagnostic(TAG, Diagnostic.error(
                node != null ? node.getPosition() : null, message));
    }

    private Symbol resolveType(Typed type) {
        if (type == null)
            return null;
        return table.resolve(type, substitutions(), unresolved -> {
            String name = unresolved != null ? unresolved.getName() : "<unknown>";
            report(unresolved, UNRESOLVED_SYMBOL.format(name));
        });
    }

    private Map<String, Symbol> substitutions() {
        Map<String, Symbol> subs = new LinkedHashMap<>();
        if (currentClass != null)
            subs.putAll(currentClass.getTypeParameters());
        if (currentCallable != null)
            subs.putAll(currentCallable.getTypeParameters());
        if (currentClass != null)
            subs.put("Self", currentClass);
        return subs;
    }

    private Map<String, Symbol> getSubstitutions(Symbol type) {
        if (type != null && type.isParameterized())
            return type.asParameterized().getTypeArguments();
        return Map.of();
    }

    private Symbol substitute(Symbol type, Map<String, Symbol> subs) {
        if (type == null || subs == null || subs.isEmpty())
            return type;

        if (type.isTypeParameter()) {
            Symbol replaced = subs.get(type.getName());
            return replaced != null ? replaced : type;
        }

        if (type.isParameterized()) {
            ParameterizedSymbol p = type.asParameterized();
            Map<String, Symbol> newArgs = new LinkedHashMap<>();
            for (Map.Entry<String, Symbol> entry : p.getTypeArguments().entrySet())
                newArgs.put(entry.getKey(), substitute(entry.getValue(), subs));
            return new ParameterizedSymbol(p.getBase(), newArgs);
        }

        return type;
    }

    private Symbol typeOf(Symbol symbol) {
        if (symbol == null)
            return null;
        if (symbol.isField())
            return symbol.asField().getType();
        if (symbol.isMethod())
            return symbol.asMethod().getType();
        if (symbol.isParameter())
            return symbol.asParameter().getType();
        return symbol;
    }

    private Symbol resolveExprType(Expr e) {
        return resolveExprType(e, expr(e));
    }

    private Symbol resolveExprType(Expr e, Symbol resolved) {
        if (e == null || resolved == null)
            return null;

        Map<String, Symbol> subs = substitutions();
        if (e instanceof MemberExpr m) {
            Symbol objectType = resolveExprType(m.object);
            subs = new LinkedHashMap<>(subs);
            subs.putAll(getSubstitutions(objectType));
        } else if (e instanceof CallExpr c && c.callee instanceof MemberExpr m) {
            Symbol objectType = resolveExprType(m.object);
            subs = new LinkedHashMap<>(subs);
            subs.putAll(getSubstitutions(objectType));
        }

        return substitute(typeOf(resolved), subs);
    }

    private boolean isFinal(Symbol s) {
        if (s == null || !s.isMember())
            return false;
        return s.asMember().hasModifier(Modifier.FINAL);
    }

    private String describeTarget(Expr e) {
        if (e instanceof RefExpr r && r.name != null)
            return r.name.source;
        if (e instanceof MemberExpr m && m.name != null)
            return m.name.source;
        return "<expr>";
    }

    private String describeSymbol(Symbol s) {
        if (s == null)
            return "<null>";
        if (s.isField())
            return "field";
        if (s.isMethod())
            return "method";
        if (s.isClass())
            return "class";
        if (s.isParameter())
            return "parameter";
        if (s.isTypeParameter())
            return "type parameter";
        if (s.isParameterized())
            return "parameterized type";
        return s.getClass().getSimpleName();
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
        if (declaration.members != null)
            declaration.members.forEach(m -> m.accept(this));

        currentClass = previousClass;
        return null;
    }

    @Override
    public Void visitTypeParameterDecl(TypeParameterDecl declaration) {
        return null;
    }

    @Override
    public Void visitSuperDecl(SuperDecl declaration) {
        return null;
    }

    @Override
    public Void visitFieldDecl(FieldDecl declaration) {
        FieldSymbol symbol = declaration.symbol != null
                ? declaration.symbol.asField()
                : null;
        if (symbol == null || symbol.node != declaration)
            return null;

        if (declaration.value != null) {
            Symbol init = resolveExprType(declaration.value);
            Symbol fieldType = symbol.getType();
            if (init != null && fieldType != null && !table.isAssignable(init, fieldType)) {
                report(declaration.value, INCOMPATIBLE_VARIABLE_INITIALIZER.format(
                        symbol.getName(),
                        init.getName(),
                        fieldType.getName()));
            }
        }
        return null;
    }

    @Override
    public Void visitMethodDecl(MethodDecl declaration) {
        MethodSymbol symbol = currentClass != null
                ? currentClass.getDeclaredFun(declaration.name.source)
                : null;
        if (symbol == null || symbol.node != declaration)
            return null;

        analyzeCallable(declaration, symbol);
        return null;
    }

    private void analyzeCallable(CallableDecl declaration, CallableSymbol symbol) {
        CallableSymbol previousCallable = currentCallable;
        SymbolScope previousScope = scope;

        currentCallable = symbol;
        scope = scope.child("<callable:" + symbol.getName() + ">");

        for (ParameterSymbol p : symbol.getParameters().values())
            scope.putLocal(p.getName(), p);

        if (declaration.typeParameters != null)
            declaration.typeParameters.forEach(p -> p.accept(this));
        if (declaration.parameters != null)
            declaration.parameters.forEach(p -> p.accept(this));

        if (declaration instanceof MethodDecl && ((MethodDecl) declaration).body != null)
            stmt(((MethodDecl) declaration).body);

        scope = previousScope;
        currentCallable = previousCallable;
    }

    @Override
    public Void visitParameterDecl(ParameterDecl declaration) {
        ParameterSymbol symbol = declaration.symbol != null
                ? declaration.symbol.asParameter()
                : null;
        if (symbol == null || symbol.node != declaration)
            return null;

        if (declaration.init != null && symbol.getType() != null) {
            Symbol init = resolveExprType(declaration.init);
            if (init != null && !table.isAssignable(init, symbol.getType())) {
                report(declaration.init, INCOMPATIBLE_PARAMETER_INITIALIZER.format(
                        symbol.getName(),
                        init.getName(),
                        symbol.getType().getName()));
            }
        }
        return null;
    }

    @Override
    public Void visitBlockStmt(BlockStmt s) {
        SymbolScope previous = scope;
        scope = scope.child("<block>");
        try {
            for (Stmt inner : s.statements)
                stmt(inner);
        } finally {
            scope = previous;
        }
        return null;
    }

    @Override
    public Void visitLetStmt(LetStmt s) {
        if (scope.hasLocal(s.name.source)) {
            report(s, REDEFINED_LOCAL.format(s.name.source));
            return null;
        }

        Symbol type = null;
        Symbol init = null;

        if (s.type != null)
            type = resolveType(s.type);
        if (s.value != null) {
            init = resolveExprType(s.value);
            if (type == null)
                type = init;
        }

        if (type == null) {
            report(s, UNRESOLVED_VARIABLE_TYPE.format(s.name.source));
            return null;
        }

        if (init != null && !table.isAssignable(init, type)) {
            report(s.value, INCOMPATIBLE_VARIABLE_INITIALIZER.format(
                    s.name.source, init.getName(), type.getName()));
        }

        scope.putLocal(s.name.source, type);
        return null;
    }

    @Override
    public Void visitIfStmt(IfStmt s) {
        Symbol cond = resolveExprType(s.condition);
        if (cond != null && !table.isBool(cond))
            report(s.condition, CONDITION_MUST_BE_BOOL.format(cond.getName()));

        stmt(s.thenBranch);
        stmt(s.elseBranch);
        return null;
    }

    @Override
    public Void visitWhileStmt(WhileStmt s) {
        Symbol cond = resolveExprType(s.condition);
        if (cond != null && !table.isBool(cond))
            report(s.condition, CONDITION_MUST_BE_BOOL.format(cond.getName()));

        loopDepth++;
        try {
            stmt(s.body);
        } finally {
            loopDepth--;
        }
        return null;
    }

    @Override
    public Void visitReturnStmt(ReturnStmt s) {
        if (s.value != null) {
            Symbol value = resolveExprType(s.value);
            Symbol expected = currentCallable != null ? currentCallable.getType() : null;
            if (value != null && expected != null && !table.isAssignable(value, expected))
                report(s.value, RETURN_TYPE_MISMATCH.format(expected.getName(), value.getName()));
        }
        return null;
    }

    @Override
    public Void visitBreakStmt(BreakStmt s) {
        if (loopDepth == 0)
            report(s, BREAK_OUTSIDE_LOOP.format());
        return null;
    }

    @Override
    public Void visitContinueStmt(ContinueStmt s) {
        if (loopDepth == 0)
            report(s, CONTINUE_OUTSIDE_LOOP.format());
        return null;
    }

    @Override
    public Void visitExprStmt(ExprStmt s) {
        expr(s.expression);
        return null;
    }

    @Override
    public Symbol visitLiteralExpr(LiteralExpr e) {
        switch (e.type) {
            case LiteralExpr.NULL:
                return table.getNull();
            case LiteralExpr.BOOL:
                return table.getBool();
            case LiteralExpr.INT:
                return table.getInt();
            case LiteralExpr.FLOAT:
                return table.getFloat();
            case LiteralExpr.STRING:
                return table.getString();
            default:
                return null;
        }
    }

    @Override
    public Symbol visitParenthesizedExpr(ParenthesizedExpr e) {
        return expr(e.inner);
    }

    @Override
    public Symbol visitRefExpr(RefExpr e) {
        String name = e.name != null ? e.name.source : "";

        Symbol local = scope.resolve(name);
        if (local != null) {
            e.symbol = local;
            return local;
        }

        if (currentCallable != null) {
            ParameterSymbol param = currentCallable.getParameter(name);
            if (param != null) {
                e.symbol = param;
                return param;
            }
        }

        if (currentClass != null) {
            ParameterSymbol param = currentClass.getParameter(name);
            if (param != null) {
                e.symbol = param;
                return param;
            }

            MemberSymbol member = currentClass.getMember(name);
            if (member != null) {
                e.symbol = member;
                return member;
            }
        }

        ClassSymbol cls = table.getClass(name);
        if (cls != null) {
            e.symbol = cls;
            return cls;
        }

        report(e, UNRESOLVED_SYMBOL.format(name));
        return null;
    }

    @Override
    public Symbol visitMemberExpr(MemberExpr e) {
        Symbol objectType = resolveExprType(e.object);
        if (objectType == null)
            return null;

        ClassSymbol base = table.getBaseClass(objectType);
        if (base == null) {
            report(e, MEMBER_ACCESS_ON_NON_CLASS.format(objectType.getName()));
            return null;
        }

        String name = e.name != null ? e.name.source : "";
        MemberSymbol member = base.getMember(name);
        if (member == null) {
            report(e, UNRESOLVED_MEMBER.format(name, base.getName()));
            return null;
        }

        e.symbol = member;
        return member;
    }

    @Override
    public Symbol visitCallExpr(CallExpr e) {
        Symbol callee = expr(e.callee);
        if (callee == null)
            return null;

        if (!callee.isMethod()) {
            report(e, NOT_CALLABLE.format(callee.getName()));
            return null;
        }

        MethodSymbol method = callee.asMethod();
        Map<String, ParameterSymbol> params = method.getParameters();

        Map<String, Symbol> subs = substitutions();
        if (e.callee instanceof MemberExpr m) {
            Symbol objectType = resolveExprType(m.object);
            subs = new LinkedHashMap<>(subs);
            subs.putAll(getSubstitutions(objectType));
        }

        if (e.arguments.size() > params.size()) {
            report(e, TOO_MANY_ARGUMENTS.format());
            return null;
        }

        int index = 0;
        for (ParameterSymbol param : params.values()) {
            if (index >= e.arguments.size()) {
                report(e, MISSING_ARGUMENT.format(param.getName()));
                break;
            }
            Symbol argType = resolveExprType(e.arguments.get(index));
            Symbol paramType = substitute(param.getType(), subs);
            if (argType != null && paramType != null
                    && !table.isAssignable(argType, paramType)) {
                report(e.arguments.get(index), ARGUMENT_TYPE_MISMATCH.format(
                        argType.getName(), param.getName(), paramType.getName()));
            }
            index++;
        }

        return method;
    }

    @Override
    public Symbol visitAssignExpr(AssignExpr e) {
        Symbol target = expr(e.target);
        Symbol valueType = resolveExprType(e.value);

        if (target == null || valueType == null)
            return null;

        if (!(target.isField() || target.isParameter())) {
            report(e.target, INVALID_ASSIGNMENT_TARGET.format(
                    describeTarget(e.target),
                    describeSymbol(target)));
            return null;
        }

        if (isFinal(target)) {
            report(e.target, CANNOT_ASSIGN_FINAL.format(target.getName()));
            return null;
        }

        Symbol targetType = resolveExprType(e.target, target);
        if (!table.isAssignable(valueType, targetType)) {
            report(e, INCOMPATIBLE_ASSIGNMENT.format(
                    valueType.getName(), target.getName(), targetType.getName()));
        }

        return targetType;
    }
}