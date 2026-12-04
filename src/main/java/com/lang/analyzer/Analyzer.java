// ./src/main/java/com/lang/analyzer/Analyzer.java
package com.lang.analyzer;

import static com.lang.analyzer.AnalyzingErrorCode.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.lang.ast.*;
import com.lang.symbol.*;
import com.lang.unit.CompilationUnit;
import com.lang.util.Diagnostic;
import com.lang.util.Positioned;

public class Analyzer implements ExprVisitor<SymbolResult>, StmtVisitor<Void>, DeclVisitor<Void> {

    private final SymbolTable table;
    private final CompilationUnit unit;

    private ClassSymbol currentClass;
    private CallableSymbol currentCallable;
    private SymbolScope scope;

    public Analyzer(SymbolTable table, CompilationUnit unit) {
        this.table = table;
        this.unit = unit;
        this.scope = new SymbolScope("<global>");
    }

    public void analyze() {
        checkLinkedSymbols();
        for (FieldDecl declaration : unit.getFields())
            declaration.accept(this);
        for (MethodDecl declaration : unit.getMethods())
            declaration.accept(this);
        for (ClassDecl declaration : unit.getClasses())
            declaration.accept(this);
        for (OperatorDecl declaration : unit.getOperators())
            declaration.accept(this);
    }

    private void checkLinkedSymbols() {
        for (ClassDecl declaration : unit.getClasses()) {
            if (declaration.symbol == null || !declaration.symbol.isClass())
                continue;
            ClassSymbol symbol = declaration.symbol.asClass();
            checkOverrides(symbol);
            checkDuplicatedMethods(symbol);
            checkDuplicatedFields(symbol);
            checkDuplicatedOperators(symbol);
        }
        checkGlobalMemberDuplicates();
        List<OperatorSymbol> globalOperators = unit.getOperators().stream()
                .map(declaration -> declaration.symbol != null
                        ? declaration.symbol.asOperator()
                        : null)
                .filter(operator -> operator != null)
                .toList();
        checkGlobalOperators(globalOperators);
    }

    private void checkGlobalMemberDuplicates() {
        List<FieldSymbol> declaredFields = unit.getFields().stream()
                .map(declaration -> declaration.symbol != null
                        ? declaration.symbol.asField()
                        : null)
                .filter(field -> field != null)
                .toList();
        List<MethodSymbol> declaredMethods = unit.getMethods().stream()
                .map(declaration -> declaration.symbol != null
                        ? declaration.symbol.asMethod()
                        : null)
                .filter(method -> method != null)
                .toList();

        List<FieldSymbol> previousFields = new ArrayList<>();
        for (FieldSymbol field : table.getFields()) {
            if (declaredFields.contains(field)) {
                boolean duplicated = previousFields.stream()
                        .anyMatch(previous -> previous.getName().equals(field.getName()));
                if (!duplicated) {
                    duplicated = table.getMethods().stream()
                            .anyMatch(method -> method.getName().equals(field.getName()));
                }
                if (duplicated) {
                    error(field.node, DUPLICATED_FIELD.format(field.getName(), "global"));
                }
            }
            previousFields.add(field);
        }

        List<MethodSymbol> previousMethods = new ArrayList<>();
        for (MethodSymbol method : table.getMethods()) {
            if (declaredMethods.contains(method)) {
                boolean duplicated = previousMethods.stream()
                        .anyMatch(previous -> previous.getName().equals(method.getName())
                                && sameParameterTypes(method, previous));
                if (duplicated) {
                    error(method.node, DUPLICATED_METHOD.format(method.getName(), "global"));
                } else {
                    boolean fieldConflict = table.getFields().stream()
                            .anyMatch(field -> field.getName().equals(method.getName()))
                            && declaredFields.stream()
                                    .noneMatch(field -> field.getName().equals(method.getName()));
                    if (fieldConflict) {
                        error(method.node, DUPLICATED_FIELD.format(method.getName(), "global"));
                    }
                }
            }
            previousMethods.add(method);
        }
    }

    private void checkOverrides(ClassSymbol symbol) {
        for (MethodSymbol method : symbol.getDeclaredMethods()) {
            List<Symbol> parameterTypes = parameterTypes(method);
            if (parameterTypes == null)
                continue;

            Set<MethodSymbol> checkedInherited = new java.util.LinkedHashSet<>();
            for (ClassSymbol parent : symbol.getBaseSupers()) {
                List<MethodSymbol> inheritedMethods = table.findMethod(
                        parent, method.getName(), parameterTypes);
                for (MethodSymbol inherited : inheritedMethods) {
                    if (!checkedInherited.add(inherited))
                        continue;
                    if (method.getType() == null || inherited.getType() == null)
                        continue;
                    if (!table.isAssignable(method.getType(), inherited.getType())) {
                        error(method.node, INVALID_OVERRIDE.format(
                                method.getType().getName(),
                                method.getName(),
                                inherited.getType().getName()));
                    }
                }
            }
        }

        for (OperatorSymbol operator : symbol.getDeclaredOperators()) {
            List<Symbol> parameterTypes = parameterTypes(operator);
            if (parameterTypes == null)
                continue;

            Set<OperatorSymbol> checkedInherited = new java.util.LinkedHashSet<>();
            for (ClassSymbol parent : symbol.getBaseSupers()) {
                List<OperatorSymbol> inheritedOperators = table.findOperator(
                        parent, operator.getKind(), operator.getOperator(), parameterTypes);
                for (OperatorSymbol inherited : inheritedOperators) {
                    if (!checkedInherited.add(inherited))
                        continue;
                    if (operator.getType() == null || inherited.getType() == null)
                        continue;
                    if (!table.isAssignable(operator.getType(), inherited.getType())) {
                        error(operator.node, INVALID_OVERRIDE.format(
                                operator.getType().getName(),
                                operator.getName(),
                                inherited.getType().getName()));
                    }
                }
            }
        }
    }

    private void checkDuplicatedMethods(ClassSymbol symbol) {
        List<MethodSymbol> methods = symbol.getDeclaredMethods();
        for (int i = 0; i < methods.size(); i++) {
            MethodSymbol method = methods.get(i);
            for (int j = 0; j < i; j++) {
                MethodSymbol previous = methods.get(j);
                if (method.getName().equals(previous.getName())
                        && sameParameterTypes(method, previous)) {
                    error(method.node, DUPLICATED_METHOD.format(
                            method.getName(), symbol.getName()));
                    break;
                }
            }
        }
    }

    private void checkDuplicatedFields(ClassSymbol symbol) {
        List<FieldSymbol> fields = symbol.getDeclaredFields();
        for (int i = 0; i < fields.size(); i++) {
            FieldSymbol field = fields.get(i);
            boolean duplicated = false;
            for (MethodSymbol method : symbol.getDeclaredMethods()) {
                if (method.getName().equals(field.getName())) {
                    duplicated = true;
                    break;
                }
            }
            for (int j = 0; !duplicated && j < i; j++)
                duplicated = fields.get(j).getName().equals(field.getName());
            if (duplicated) { error(field.node, DUPLICATED_FIELD.format(
                    field.getName(), symbol.getName())); }
        }
    }

    private void checkDuplicatedOperators(ClassSymbol symbol) { checkDuplicatedOperators(symbol.getDeclaredOperators(), symbol.getName()); }

    private void checkDuplicatedOperators(List<OperatorSymbol> operators, String scopeName) {
        for (int i = 0; i < operators.size(); i++) {
            OperatorSymbol operator = operators.get(i);
            checkOperatorArity(operator, scopeName);
            for (int j = 0; j < i; j++) {
                OperatorSymbol previous = operators.get(j);
                if (isDuplicateOperator(operator, previous)) {
                    reportDuplicatedOperator(operator, scopeName);
                    break;
                }
            }
        }
    }

    private void checkGlobalOperators(List<OperatorSymbol> declaredOperators) {
        List<OperatorSymbol> previousOperators = new ArrayList<>();
        for (OperatorSymbol operator : table.getOperators()) {
            if (declaredOperators.contains(operator)) {
                checkOperatorArity(operator, "global");
                for (OperatorSymbol previous : previousOperators) {
                    if (isDuplicateOperator(operator, previous)) {
                        reportDuplicatedOperator(operator, "global");
                        break;
                    }
                }
            }
            previousOperators.add(operator);
        }
    }

    private void checkOperatorArity(OperatorSymbol operator, String scopeName) {
        int expectedOperands = operator.getDeclaringClass() == null
                ? (operator.getKind() == Operator.INFIX ? 2 : 1)
                : (operator.getKind() == Operator.INFIX ? 1 : 0);
        if (operator.getParameters().size() != expectedOperands) {
            error(operator.node, INVALID_OPERATOR_ARITY.format(
                    operator.getName(), scopeName, expectedOperands,
                    operator.getParameters().size()));
        }
    }

    private boolean isDuplicateOperator(OperatorSymbol operator, OperatorSymbol previous) {
        return operator.getKind() == previous.getKind()
                && operator.getLexeme().equals(previous.getLexeme())
                && sameParameterTypes(operator, previous);
    }

    private void reportDuplicatedOperator(OperatorSymbol operator, String scopeName) {
        error(operator.node, DUPLICATED_OPERATOR.format(operator.getName(), scopeName));
    }

    private boolean sameParameterTypes(CallableSymbol left, CallableSymbol right) {
        List<Symbol> leftTypes = parameterTypes(left);
        List<Symbol> rightTypes = parameterTypes(right);
        if (leftTypes == null || rightTypes == null || leftTypes.size() != rightTypes.size())
            return false;
        for (int i = 0; i < leftTypes.size(); i++) {
            if (!table.isSametype(leftTypes.get(i), rightTypes.get(i)))
                return false;
        }
        return true;
    }

    private List<Symbol> parameterTypes(CallableSymbol callable) {
        List<Symbol> types = new ArrayList<>();
        for (ParameterSymbol parameter : callable.getParameters().values()) {
            Symbol type = parameter.getType();
            if (type == null)
                return null;
            types.add(type);
        }
        return types;
    }

    private SymbolResult expr(Expr e) {
        if (e == null)
            return null;
        return e.accept(this);
    }

    private void stmt(Stmt s) {
        if (s == null)
            return;
        s.accept(this);
    }

    private void block(BlockStmt blk) {
        if (blk == null || blk.statements == null)
            return;
        for (Stmt s : blk.statements)
            stmt(s);
    }

    private boolean isGhostName(Identifier id) { return id == null || id.source == null || id.source.isEmpty(); }

    private Symbol typeOf(Typed type) {
        if (type == null)
            return null;
        return table.resolve(type, typeSubstitutions(), null);
    }

    private Map<String, Symbol> typeSubstitutions() {
        Map<String, Symbol> substitutions = new java.util.LinkedHashMap<>();
        if (currentClass != null)
            substitutions.putAll(currentClass.getTypeParameters());
        if (currentCallable != null)
            substitutions.putAll(currentCallable.getTypeParameters());
        return substitutions;
    }

    private Symbol typeValueOf(Symbol s) {
        if (s == null)
            return null;
        if (s.isMethod() || s.isOperator())
            return null;
        return table.unwrap(s);
    }

    private boolean isCallable(Symbol s) { return s != null && (s.isMethod() || s.isOperator()); }

    private Symbol typeValueOf(SymbolResult result) {
        return result != null ? result.getType() : null;
    }

    private boolean isCallable(SymbolResult result) {
        return result != null && isCallable(result.getRaw()) && result.getType() == null;
    }

    private Symbol substituteType(Symbol type, Map<String, Symbol> substitutions) {
        return substituteType(type, substitutions, new java.util.LinkedHashSet<>());
    }

    private Symbol substituteType(
            Symbol type, Map<String, Symbol> substitutions, Set<String> resolving) {
        if (type == null || substitutions == null || substitutions.isEmpty())
            return type;
        if (type.isTypeParameter()) {
            String name = type.getName();
            Symbol replacement = substitutions.get(name);
            if (replacement == null || replacement == type || !resolving.add(name))
                return type;
            return substituteType(replacement, substitutions, resolving);
        }
        if (!type.isParameterized())
            return type;

        ParameterizedSymbol parameterized = type.asParameterized();
        Map<String, Symbol> arguments = new java.util.LinkedHashMap<>();
        boolean changed = false;
        for (Map.Entry<String, Symbol> argument : parameterized.getTypeArguments().entrySet()) {
            Symbol substituted = substituteType(argument.getValue(), substitutions,
                    new java.util.LinkedHashSet<>(resolving));
            arguments.put(argument.getKey(), substituted);
            changed |= substituted != argument.getValue();
        }
        return changed
                ? new ParameterizedSymbol(parameterized.getBase(), arguments)
                : parameterized;
    }

    private void reportCallableAsValue(Symbol raw, Positioned at) {
        if (raw == null || at == null)
            return;
        error(at, CALLEE_USED_AS_VALUE.format(raw.getName(), describe(raw)));
    }

    private String describe(Symbol s) {
        if (s == null)
            return "<unknown>";
        if (s.isMethod())
            return "function";
        if (s.isOperator())
            return "operator";
        if (s.isClass())
            return "class";
        if (s.isParameterized())
            return "parameterized class";
        if (s.isTypeParameter())
            return "type parameter";
        if (s.isField())
            return "variable";
        if (s.isParameter())
            return "parameter";
        return "symbol";
    }

    private void pushScope(String name) { this.scope = scope.child(name); }

    private void popScope() { if (scope.getParent() != null)
        this.scope = scope.getParent(); }

    private void declareLocal(String name, Symbol symbol) {
        if (name == null || name.isEmpty() || symbol == null)
            return;
        scope.putLocal(name, symbol);
    }

    private void error(Positioned p, String message) {
        if (p == null)
            return;
        unit.addDiagnostic(TAG, Diagnostic.error(p.getPosition(), message));
    }

    // ---------------------------------------------------------------------
    // Declarações
    // ---------------------------------------------------------------------

    @Override
    public Void visitClassDecl(ClassDecl declaration) {
        if (declaration == null)
            return null;
        ClassSymbol symbol = declaration.symbol != null
                ? declaration.symbol.asClass()
                : null;
        if (symbol == null || symbol.node != declaration)
            return null;

        ClassSymbol previousClass = currentClass;
        CallableSymbol previousCallable = currentCallable;
        SymbolScope previousScope = scope;

        currentClass = symbol;
        currentCallable = null;
        scope = new SymbolScope("<class " + symbol.getName() + ">");

        if (declaration.typeParameters != null)
            declaration.typeParameters.forEach(this::visitTypeParameterDecl);
        if (declaration.parameters != null)
            declaration.parameters.forEach(this::visitParameterDecl);
        if (declaration.supers != null)
            declaration.supers.forEach(this::visitSuperDecl);

        if (declaration.members != null)
            declaration.members.forEach(m -> {
                if (m != null)
                    m.accept(this);
            });

        currentClass = previousClass;
        currentCallable = previousCallable;
        scope = previousScope;
        return null;
    }

    @Override
    public Void visitTypeParameterDecl(TypeParameterDecl declaration) {
        if (declaration == null || declaration.symbol == null)
            return null;
        TypeParameterSymbol tp = declaration.symbol.asTypeParameter();
        if (tp == null)
            return null;
        for (Symbol bound : tp.getBounds().values()) {
            if (bound == null)
                error(declaration, UNRESOLVED_BOUND.format(tp.getName()));
        }
        return null;
    }

    @Override
    public Void visitSuperDecl(SuperDecl declaration) {
        if (declaration == null || declaration.symbol == null)
            return null;
        SuperSymbol sup = declaration.symbol.asSuper();
        if (sup == null)
            return null;
        Symbol type = sup.getType();
        if (type == null)
            error(declaration, UNRESOLVED_SUPER.format(sup.getName()));
        return null;
    }

    @Override
    public Void visitFieldDecl(FieldDecl declaration) {
        if (declaration == null || declaration.symbol == null)
            return null;
        FieldSymbol var = declaration.symbol.asField();
        if (var == null || var.node != declaration)
            return null;

        Symbol declaredType = var.getType();
        Symbol inferredType = null;

        if (declaration.value != null) {
            SymbolResult result = expr(declaration.value);
            if (isCallable(result)) {
                reportCallableAsValue(result.getRaw(), declaration.value);
                return null;
            }
            inferredType = typeValueOf(result);
            if (var.isNonnull() && result != null && result.isNullable()) {
                error(declaration.value, NULLABLE_VALUE_FOR_NONNULL.format(var.getName()));
            } else if (inferredType != null && declaredType != null
                    && !table.isAssignable(inferredType, declaredType)) {
                error(declaration.value, INCOMPATIBLE_VARIABLE_INITIALIZER.format(
                        var.getName(),
                        typeName(inferredType),
                        typeName(declaredType)));
            }
        }

        Symbol effectiveType = declaredType != null ? declaredType : inferredType;
        if (effectiveType == null) { error(declaration, UNRESOLVED_VARIABLE_TYPE.format(var.getName())); }
        return null;
    }

    @Override
    public Void visitMethodDecl(MethodDecl declaration) {
        if (declaration == null || declaration.symbol == null)
            return null;
        MethodSymbol fun = declaration.symbol.asMethod();
        if (fun == null || fun.node != declaration)
            return null;
        analyzeCallable(declaration, fun);
        return null;
    }

    @Override
    public Void visitOperatorDecl(OperatorDecl declaration) {
        if (declaration == null || declaration.symbol == null)
            return null;
        OperatorSymbol op = declaration.symbol.asOperator();
        if (op == null || op.node != declaration)
            return null;
        analyzeCallable(declaration, op);
        return null;
    }

    private void analyzeCallable(CallableDecl declaration, CallableSymbol symbol) {
        CallableSymbol previousCallable = currentCallable;
        SymbolScope previousScope = scope;

        currentCallable = symbol;
        scope = new SymbolScope("<callable " + symbol.getName() + ">");

        if (currentClass != null) { declareLocal("this", currentClass); }

        if (declaration.typeParameters != null)
            declaration.typeParameters.forEach(this::visitTypeParameterDecl);

        if (declaration.parameters != null)
            declaration.parameters.forEach(this::visitParameterDecl);

        if (declaration.type != null) {
            Symbol returnType = typeOf(declaration.type);
            if (returnType == null) { error(declaration.type, UNRESOLVED_VARIABLE_TYPE.format(symbol.getName())); }
        }

        if (declaration instanceof MethodDecl funDecl && funDecl.body != null)
            block(funDecl.body);
        else if (declaration instanceof OperatorDecl opDecl && opDecl.body != null)
            block(opDecl.body);

        currentCallable = previousCallable;
        scope = previousScope;
    }

    @Override
    public Void visitParameterDecl(ParameterDecl declaration) {
        if (declaration == null || declaration.symbol == null)
            return null;
        ParameterSymbol param = declaration.symbol.asParameter();
        if (param == null)
            return null;

        if (declaration.type != null) {
            Symbol t = typeOf(declaration.type);
            if (t == null) { error(declaration.type, UNRESOLVED_PARAMETER_TYPE.format(param.getName())); }
        }

        return null;
    }

    // ---------------------------------------------------------------------
    // Statements
    // ---------------------------------------------------------------------

    @Override
    public Void visitBlockStmt(BlockStmt blk) {
        if (blk == null)
            return null;
        pushScope("<block>");
        blk.scope = scope;
        block(blk);
        popScope();
        return null;
    }

    @Override
    public Void visitExprStmt(ExprStmt s) {
        if (s == null || s.expression == null)
            return null;

        SymbolResult result = expr(s.expression);

        // `fun;` ou `this.fun;` sem chamada — resultado é callee puro.
        if (isCallable(result)) { reportCallableAsValue(result.getRaw(), s.expression); }
        return null;
    }

    @Override
    public Void visitLetStmt(LetStmt s) {
        if (s == null)
            return null;

        s.scope = scope;

        Symbol declaredType = s.type != null ? typeOf(s.type) : null;
        if (s.type != null && declaredType == null) { error(s.type, UNRESOLVED_VARIABLE_TYPE.format(s.name.source)); }

        Symbol inferredType = null;
        if (s.value != null) {
            SymbolResult result = expr(s.value);
            if (isCallable(result)) {
                reportCallableAsValue(result.getRaw(), s.value);
                return null;
            }
            inferredType = typeValueOf(result);
            if (inferredType != null && declaredType != null
                    && !table.isAssignable(inferredType, declaredType)) {
                error(s.value, INCOMPATIBLE_VARIABLE_INITIALIZER.format(
                        s.name.source,
                        typeName(inferredType),
                        typeName(declaredType)));
            }
        }

        Symbol effectiveType = declaredType != null ? declaredType : inferredType;
        if (effectiveType == null)
            effectiveType = table.getAny();

        FieldSymbol local = new FieldSymbol(s.name.source);
        local.node = s;
        local.setType(effectiveType);
        if (currentClass != null)
            local.setDeclaringClass(currentClass);

        declareLocal(s.name.source, local);
        s.symbol = local;
        return null;
    }

    @Override
    public Void visitIfStmt(IfStmt s) {
        if (s == null)
            return null;

        Symbol condType = typeValueOf(expr(s.condition));
        if (condType != null && !table.isBool(condType) && !table.isAny(condType)) {
            error(s.condition, CONDITION_MUST_BE_BOOL.format(typeName(condType)));
        }

        if (s.thenBranch != null)
            stmt(s.thenBranch);
        if (s.elseBranch != null)
            stmt(s.elseBranch);
        return null;
    }

    @Override
    public Void visitWhileStmt(WhileStmt s) {
        if (s == null)
            return null;

        Symbol condType = typeValueOf(expr(s.condition));
        if (condType != null && !table.isBool(condType) && !table.isAny(condType)) {
            error(s.condition, CONDITION_MUST_BE_BOOL.format(typeName(condType)));
        }

        if (s.body != null)
            stmt(s.body);
        return null;
    }

    @Override
    public Void visitBreakStmt(BreakStmt s) { return null; }

    @Override
    public Void visitContinueStmt(ContinueStmt s) { return null; }

    @Override
    public Void visitReturnStmt(ReturnStmt s) {
        if (s == null)
            return null;

        Symbol expected = currentCallable != null ? currentCallable.getType() : null;

        if (s.value == null) {
            if (expected != null && !table.isVoid(expected) && !table.isAny(expected)) {
                error(s, RETURN_TYPE_MISMATCH.format("Void", typeName(expected)));
            }
            return null;
        }

        SymbolResult result = expr(s.value);
        if (isCallable(result)) {
            reportCallableAsValue(result.getRaw(), s.value);
            return null;
        }

        Symbol actual = typeValueOf(result);
        if (actual == null)
            return null;

        if (currentCallable != null && currentCallable.isNonnull() && result.isNullable()) {
            error(s.value, NULLABLE_VALUE_FOR_NONNULL.format(currentCallable.getName()));
        } else if (expected != null && !table.isAssignable(actual, expected)) {
            error(s.value, RETURN_TYPE_MISMATCH.format(typeName(expected), typeName(actual)));
        }
        return null;
    }

    // ---------------------------------------------------------------------
    // Expressões
    // ---------------------------------------------------------------------

    @Override
    public SymbolResult visitLiteralExpr(LiteralExpr expr) {
        if (expr == null || expr.value == null)
            return null;
        String typeName = expr.getTypeName();
        Symbol sym = typeName != null ? table.getClass(typeName) : table.getAny();
        expr.symbol = sym;
        return SymbolResult.of(sym, sym, Map.of(), expr.isNull());
    }

    @Override
    public SymbolResult visitRefExpr(RefExpr expr) {
        if (expr == null)
            return null;

        expr.scope = scope;

        if (isGhostName(expr.name))
            return null;

        Symbol symbol = scope.resolve(expr.name.source);

        if (symbol == null && currentClass != null)
            symbol = currentClass.getParameter(expr.name.source);
        if (symbol == null && currentClass != null)
            symbol = findAccessibleMember(currentClass, expr.name.source, expr);
        if (symbol == null && currentClass != null)
            symbol = currentClass.getTypeParameter(expr.name.source);
        if (symbol == null && currentCallable != null)
            symbol = currentCallable.getParameter(expr.name.source);
        if (symbol == null && currentCallable != null)
            symbol = currentCallable.getTypeParameter(expr.name.source);
        if (symbol == null) {
            List<FieldSymbol> fields = table.findField(expr.name.source);
            if (!fields.isEmpty())
                symbol = fields.get(0);
        }
        if (symbol == null) {
            List<MethodSymbol> methods = table.findMethod(expr.name.source);
            if (!methods.isEmpty())
                symbol = methods.get(0);
        }
        if (symbol == null)
            symbol = table.getClass(expr.name.source);

        if (symbol == null) {
            error(expr, UNRESOLVED_SYMBOL.format(expr.name.source));
            return null;
        }

        expr.symbol = symbol;
        Map<String, Symbol> substitutions = typeSubstitutions();
        Symbol type = isCallable(symbol)
                ? null
                : substituteType(table.unwrap(symbol) != null ? table.unwrap(symbol) : symbol,
                        substitutions);
        boolean nullable = !expr.name.source.equals("this")
                && (symbol instanceof MemberSymbol member
                        ? member.isNullable() && table.isNullable(type)
                        : symbol.isParameter() && table.isNullable(type));
        return SymbolResult.of(symbol, type, substitutions, nullable);
    }

    @Override
    public SymbolResult visitParenthesizedExpr(ParenthesizedExpr expr) {
        if (expr == null || expr.inner == null)
            return null;
        SymbolResult innerResult = expr(expr.inner);
        expr.symbol = expressionSymbol(innerResult);
        return SymbolResult.of(innerResult);
    }

    @Override
    public SymbolResult visitMemberExpr(MemberExpr expr) {
        if (expr == null || expr.object == null)
            return null;

        SymbolResult objectResult = expr(expr.object);
        if (objectResult == null)
            return null;

        Symbol objectType = typeValueOf(objectResult);
        ClassSymbol base = table.getBaseClass(objectType);
        Symbol owner = base != null ? base : objectType;

        if (base == null && (objectType == null || !objectType.isTypeParameter())) {
            if (!isGhostName(expr.name)) { error(expr, MEMBER_ACCESS_ON_NON_CLASS.format(typeName(objectType))); }
            return null;
        }

        if (isGhostName(expr.name)) {
            expr.symbol = owner;
            return SymbolResult.of(owner, objectType, objectResult.getSubstitutions());
        }

        boolean typeQualified = expr.object.symbol != null && expr.object.symbol.isClass();
        MemberSymbol member = typeQualified
                ? findQualifiedAccessibleMember(owner, expr.name.source, expr)
                : findAccessibleMember(owner, expr.name.source, expr);
        if (member == null) {
            MemberSymbol inaccessible = typeQualified
                    ? findDeclaredInaccessibleMember(owner, expr.name.source)
                    : findInaccessibleMember(owner, expr.name.source);
            if (inaccessible == null)
                error(expr, UNRESOLVED_MEMBER.format(expr.name.source, owner.getName()));
            return null;
        }

        Map<String, Symbol> substitutions = memberTypeSubstitutions(objectType, member);
        Symbol memberType = isCallable(member)
                ? null
                : substituteType(table.unwrap(member), substitutions);
        expr.symbol = member;
        return SymbolResult.of(
                member, memberType, substitutions,
                member.isNullable()
                        && (memberType == null || table.isNullable(memberType)));
    }

    @Override
    public SymbolResult visitCallExpr(CallExpr expr) {
        if (expr == null || expr.callee == null)
            return null;

        SymbolResult calleeResult = expr(expr.callee);
        if (calleeResult == null || calleeResult.getRaw() == null)
            return null;

        Symbol calleeSymbol = calleeResult.getRaw();
        CallableSymbol callable = calleeSymbol.asCallable();
        if (callable == null) {
            ClassSymbol ctor = calleeSymbol.asClass();
            if (ctor != null) {
                List<Symbol> argumentTypes = collectArgumentTypes(expr.arguments);
                SymbolResult resolution = resolveCallableCall(
                        List.of(ctor), expr.typeArguments, argumentTypes,
                        expr,
                        calleeResult.getSubstitutions());
                if (resolution == null)
                    resolution = unresolvedCallableCall(
                            ctor, expr.typeArguments, argumentTypes,
                            expr, calleeResult.getSubstitutions());
                checkArguments(expr.arguments, argumentTypes,
                        ctor, resolution.getSubstitutions(), expr);
                expr.symbol = resolution.getType();
                return SymbolResult.of(
                        resolution.getType(), resolution.getType(),
                        resolution.getSubstitutions(), false);
            }
            error(expr, NOT_CALLABLE.format(typeName(calleeSymbol)));
            return null;
        }

        List<Symbol> argumentTypes = collectArgumentTypes(expr.arguments);
        List<CallableSymbol> candidates = callableCandidates(expr.callee, callable);
        if (callable.isMethod()
                && candidates.stream().noneMatch(candidate ->
                        candidate.getParameters().size() == argumentTypes.size())) {
            reportMethodArityMismatch(callable.getName(), candidates, argumentTypes.size(), expr);
            return null;
        }

        SymbolResult resolution = resolveCallableCall(
                candidates, expr.typeArguments, argumentTypes, expr,
                calleeResult.getSubstitutions());
        if (resolution == null)
            resolution = unresolvedCallableCall(
                    callable, expr.typeArguments, argumentTypes,
                    expr, calleeResult.getSubstitutions());

        CallableSymbol selected = resolution.getRaw().asCallable();
        if (selected != null && selected.isMember() && !isAccessible(selected))
            reportInaccessibleMember(selected, expr.callee);
        expr.callee.symbol = selected != null ? selected : callable;
        checkArguments(expr.arguments, argumentTypes, selected != null ? selected : callable,
                resolution.getSubstitutions(), expr);
        expr.symbol = resolution.getType();
        return SymbolResult.of(
                selected != null ? selected : callable,
                resolution.getType(),
                resolution.getSubstitutions(),
                (selected != null ? selected : callable).isNullable()
                        && table.isNullable(resolution.getType()));
    }

    private Symbol expressionSymbol(SymbolResult result) {
        if (result == null)
            return null;
        return result.getType() != null ? result.getType() : result.getRaw();
    }

    private void reportMethodArityMismatch(
            String name, List<CallableSymbol> candidates, int argumentCount, Positioned callSite) {
        int closestArityDifference = candidates.stream()
                .filter(CallableSymbol::isMethod)
                .mapToInt(candidate -> Math.abs(
                        candidate.getParameters().size() - argumentCount))
                .min()
                .orElse(0);

        Set<String> suggestions = new java.util.LinkedHashSet<>();
        for (CallableSymbol candidate : candidates) {
            if (!candidate.isMethod()
                    || Math.abs(candidate.getParameters().size() - argumentCount)
                            != closestArityDifference)
                continue;
            String parameters = String.join(", ",
                    candidate.getParameters().values().stream()
                            .map(parameter -> typeName(parameter.getType()))
                            .toList());
            suggestions.add("'" + name + "(" + parameters + ")'");
        }

        error(callSite, METHOD_ARITY_MISMATCH.format(
                name, argumentCount, String.join(" or ", suggestions)));
    }

    private List<CallableSymbol> callableCandidates(Expr callee, CallableSymbol callable) {
        if (!callable.isMethod())
            return List.of(callable);

        Symbol owner = methodOwner(callee);
        if (owner != null && isTypeQualifiedMember(callee))
            return new ArrayList<>(table.findDeclaredMethod(owner, callable.getName()));
        if (owner != null)
            return new ArrayList<>(table.findMethod(owner, callable.getName()));
        if (callable.getDeclaringClass() == null
                && callee instanceof RefExpr reference
                && scope.resolve(reference.name.source) == null) {
            return new ArrayList<>(table.findMethod(callable.getName()));
        }
        return List.of(callable);
    }

    private SymbolResult resolveCallableCall(
            List<? extends CallableSymbol> candidates,
            List<Typed> explicitTypeArguments,
            List<Symbol> argumentTypes,
            Positioned callSite,
            Map<String, Symbol> inheritedSubstitutions) {
        for (boolean allowAssignable : List.of(false, true)) {
            List<SymbolResult> matches = new ArrayList<>();
            for (CallableSymbol candidate : candidates) {
                Map<String, Symbol> substitutions = callSubstitutions(
                        candidate, explicitTypeArguments, argumentTypes, callSite,
                        inheritedSubstitutions, false);
                if (substitutions == null)
                    continue;

                List<Symbol> parameterTypes = instantiatedParameterTypes(candidate, substitutions);
                if (!matchesArguments(argumentTypes, parameterTypes, allowAssignable))
                    continue;

                Symbol returnType = substituteType(candidate.getType(), substitutions);
                if (candidate.isClass() && returnType == null)
                    returnType = new ParameterizedSymbol(candidate.asClass(),
                            classTypeArguments(candidate.asClass(), substitutions));
                matches.add(SymbolResult.of(
                        candidate, returnType, substitutions,
                        candidate.isNullable() && table.isNullable(returnType)));
            }
            if (!matches.isEmpty())
                return chooseCallableMatch(matches, callSite);
        }
        return null;
    }

    private SymbolResult chooseCallableMatch(
            List<SymbolResult> matches, Positioned callSite) {
        List<SymbolResult> mostSpecific = new ArrayList<>(matches);
        for (SymbolResult candidate : matches) {
            for (SymbolResult other : matches) {
                if (candidate == other)
                    continue;
                if (isMoreSpecific(other, candidate)) {
                    mostSpecific.remove(candidate);
                    break;
                }
            }
        }

        for (int i = 0; i < mostSpecific.size(); i++) {
            for (int j = i + 1; j < mostSpecific.size(); j++) {
                CallableSymbol first = mostSpecific.get(i).getRaw().asCallable();
                CallableSymbol second = mostSpecific.get(j).getRaw().asCallable();
                boolean sameSignature = sameParameterTypes(
                        instantiatedParameterTypes(first, mostSpecific.get(i).getSubstitutions()),
                        instantiatedParameterTypes(second, mostSpecific.get(j).getSubstitutions()));
                if (sameSignature
                        && first.getDeclaringClass() == second.getDeclaringClass())
                    continue;
                reportAmbiguousMember(
                        first.getName(),
                        callableDescription(first, mostSpecific.get(i)),
                        callableDescription(second, mostSpecific.get(j)),
                        callSite);
                return mostSpecific.get(i);
            }
        }
        return mostSpecific.get(0);
    }

    private boolean isMoreSpecific(SymbolResult candidate, SymbolResult other) {
        CallableSymbol candidateCallable = candidate.getRaw().asCallable();
        CallableSymbol otherCallable = other.getRaw().asCallable();
        if (candidateCallable == null || otherCallable == null)
            return false;

        List<Symbol> candidateTypes = instantiatedParameterTypes(
                candidateCallable, candidate.getSubstitutions());
        List<Symbol> otherTypes = instantiatedParameterTypes(
                otherCallable, other.getSubstitutions());
        if (candidateTypes.size() != otherTypes.size())
            return false;

        boolean strict = false;
        for (int i = 0; i < candidateTypes.size(); i++) {
            Symbol candidateType = candidateTypes.get(i);
            Symbol otherType = otherTypes.get(i);
            if (table.isSametype(candidateType, otherType))
                continue;
            if (!table.isSubtype(candidateType, otherType))
                return false;
            strict = true;
        }
        if (strict)
            return true;

        ClassSymbol candidateOwner = candidateCallable.getDeclaringClass();
        ClassSymbol otherOwner = otherCallable.getDeclaringClass();
        return candidateOwner != null && otherOwner != null
                && candidateOwner != otherOwner
                && table.isSubtype(candidateOwner, otherOwner);
    }

    private String callableDescription(
            CallableSymbol callable, SymbolResult result) {
        ClassSymbol owner = callable.getDeclaringClass();
        String ownerName = owner != null ? owner.getName() : "<global>";
        List<Symbol> parameterTypes =
                instantiatedParameterTypes(callable, result.getSubstitutions());
        String signature = String.join(", ",
                parameterTypes.stream().map(this::typeName).toList());
        return ownerName + "(" + signature + ")";
    }

    private boolean sameParameterTypes(List<Symbol> left, List<Symbol> right) {
        if (left.size() != right.size())
            return false;
        for (int i = 0; i < left.size(); i++) {
            if (!table.isSametype(left.get(i), right.get(i)))
                return false;
        }
        return true;
    }

    private SymbolResult unresolvedCallableCall(
            CallableSymbol callable,
            List<Typed> explicitTypeArguments,
            List<Symbol> argumentTypes,
            Positioned callSite,
            Map<String, Symbol> inheritedSubstitutions) {
        Map<String, Symbol> substitutions = callSubstitutions(
                callable, explicitTypeArguments, argumentTypes, callSite,
                inheritedSubstitutions, true);
        if (substitutions == null)
            substitutions = new java.util.LinkedHashMap<>(inheritedSubstitutions);
        Symbol returnType = substituteType(callable.getType(), substitutions);
        if (callable.isClass() && returnType == null)
            returnType = new ParameterizedSymbol(callable.asClass(),
                    classTypeArguments(callable.asClass(), substitutions));
        return SymbolResult.of(
                callable, returnType, substitutions,
                callable.isNullable() && table.isNullable(returnType));
    }

    private Map<String, Symbol> callSubstitutions(
            CallableSymbol callable,
            List<Typed> explicitTypeArguments,
            List<Symbol> argumentTypes,
            Positioned callSite,
            Map<String, Symbol> inheritedSubstitutions,
            boolean reportErrors) {
        Map<String, Symbol> substitutions =
                new java.util.LinkedHashMap<>(inheritedSubstitutions);
        Map<String, TypeParameterSymbol> typeParameters = callable.getTypeParameters();
        typeParameters.keySet().forEach(substitutions::remove);
        if (explicitTypeArguments != null) {
            if (explicitTypeArguments.size() != typeParameters.size()) {
                if (reportErrors) {
                    error(callSite, TYPE_ARGUMENT_COUNT_MISMATCH.format(
                            callable.getName(), typeParameters.size(),
                            explicitTypeArguments.size()));
                } else {
                    return null;
                }
            }

            int index = 0;
            for (String name : typeParameters.keySet()) {
                if (index >= explicitTypeArguments.size())
                    break;
                Typed typeArgument = explicitTypeArguments.get(index++);
                Symbol type = typeArgument != null
                        ? table.resolve(typeArgument, typeSubstitutions(), unresolved -> {
                            if (reportErrors) {
                                error(unresolved, UNRESOLVED_TYPE_ARGUMENT.format(
                                        unresolved.getName()));
                            }
                        })
                        : null;
                if (type == null)
                    return null;
                substitutions.put(name, type);
            }
        } else if (!typeParameters.isEmpty()) {
            Set<String> names = typeParameters.keySet();
            List<ParameterSymbol> parameters =
                    new ArrayList<>(callable.getParameters().values());
            boolean inferenceValid = true;
            for (int i = 0; i < Math.min(parameters.size(), argumentTypes.size()); i++) {
                inferenceValid &= inferTypeArguments(parameters.get(i).getType(),
                        argumentTypes.get(i), names, substitutions);
            }
            if (!inferenceValid)
                return null;
            for (String name : names) {
                if (!substitutions.containsKey(name)) {
                    if (reportErrors) {
                        error(callable.node, CANNOT_INFER_TYPE_ARGUMENT.format(
                                name, callable.getName()));
                    }
                    return null;
                }
            }
        }

        boolean validBounds = satisfiesBounds(callable, substitutions, reportErrors,
                explicitTypeArguments, callSite);
        if (!validBounds && !reportErrors)
            return null;
        return substitutions;
    }

    private boolean inferTypeArguments(
            Symbol parameterType,
            Symbol argumentType,
            Set<String> genericNames,
            Map<String, Symbol> substitutions) {
        if (parameterType == null || argumentType == null)
            return false;
        if (parameterType.isTypeParameter()
                && genericNames.contains(parameterType.getName())) {
            Symbol previous = substitutions.putIfAbsent(
                    parameterType.getName(), argumentType);
            return previous == null || table.isSametype(previous, argumentType);
        }
        if (parameterType.isParameterized() && argumentType.isParameterized()) {
            ParameterizedSymbol parameterized = parameterType.asParameterized();
            ParameterizedSymbol actual = argumentType.asParameterized();
            if (parameterized.getBase() != actual.getBase())
                return true;
            Map<String, Symbol> parameterArguments = parameterized.getTypeArguments();
            Map<String, Symbol> actualArguments = actual.getTypeArguments();
            if (!parameterArguments.keySet().equals(actualArguments.keySet()))
                return false;
            for (String name : parameterArguments.keySet()) {
                if (!inferTypeArguments(parameterArguments.get(name),
                        actualArguments.get(name), genericNames, substitutions))
                    return false;
            }
        }
        return true;
    }

    private boolean satisfiesBounds(
            CallableSymbol callable,
            Map<String, Symbol> substitutions,
            boolean reportErrors,
            List<Typed> explicitTypeArguments,
            Positioned callSite) {
        int index = 0;
        for (TypeParameterSymbol parameter : callable.getTypeParameters().values()) {
            Symbol argument = substitutions.get(parameter.getName());
            for (Symbol bound : parameter.getBounds().values()) {
                Symbol resolvedBound = substituteType(bound, substitutions);
                if (argument != null && resolvedBound != null
                        && !table.isAssignable(argument, resolvedBound)) {
                    if (reportErrors) {
                        Positioned location = explicitTypeArguments != null
                                && index < explicitTypeArguments.size()
                                        ? explicitTypeArguments.get(index)
                                        : callSite;
                        error(location, TYPE_ARGUMENT_BOUND_MISMATCH.format(
                                typeName(argument), typeName(resolvedBound),
                                parameter.getName()));
                    }
                    return false;
                }
            }
            index++;
        }
        return true;
    }

    private List<Symbol> instantiatedParameterTypes(
            CallableSymbol callable, Map<String, Symbol> substitutions) {
        List<Symbol> types = new ArrayList<>();
        for (ParameterSymbol parameter : callable.getParameters().values())
            types.add(substituteType(parameter.getType(), substitutions));
        return types;
    }

    private boolean matchesArguments(
            List<Symbol> argumentTypes,
            List<Symbol> parameterTypes,
            boolean allowAssignable) {
        if (argumentTypes.size() != parameterTypes.size())
            return false;
        for (int i = 0; i < argumentTypes.size(); i++) {
            Symbol argument = argumentTypes.get(i);
            Symbol parameter = parameterTypes.get(i);
            if (argument == null || parameter == null)
                return false;
            if (allowAssignable
                    ? !table.isAssignable(argument, parameter)
                    : !table.isSametype(argument, parameter))
                return false;
        }
        return true;
    }

    private Map<String, Symbol> classTypeArguments(
            ClassSymbol symbol, Map<String, Symbol> substitutions) {
        Map<String, Symbol> arguments = new java.util.LinkedHashMap<>();
        for (String name : symbol.getTypeParameters().keySet()) {
            Symbol argument = substitutions.get(name);
            if (argument != null)
                arguments.put(name, argument);
        }
        return arguments;
    }

    private Symbol methodOwner(Expr callee) {
        if (callee instanceof RefExpr reference) {
            if (scope.resolve(reference.name.source) != null)
                return null;
            return currentClass;
        }
        if (callee instanceof MemberExpr member && member.object != null) { return typeValueOf(member.object.symbol); }
        return null;
    }

    private boolean isTypeQualifiedMember(Expr callee) {
        return callee instanceof MemberExpr member
                && member.object != null
                && member.object.symbol != null
                && member.object.symbol.isClass();
    }

    private MemberSymbol findQualifiedAccessibleMember(
            Symbol owner, String name, Positioned access) {
        List<MethodSymbol> methods = table.findDeclaredMethod(owner, name);
        for (MethodSymbol method : methods) {
            if (isAccessible(method))
                return method;
        }

        List<FieldSymbol> fields = table.findDeclaredField(owner, name).stream()
                .filter(this::isAccessible)
                .toList();
        if (!fields.isEmpty())
            return chooseField(fields, access);

        List<FieldSymbol> inaccessibleFields = table.findDeclaredField(owner, name);
        MemberSymbol inaccessible = !methods.isEmpty()
                ? methods.get(0)
                : !inaccessibleFields.isEmpty() ? inaccessibleFields.get(0) : null;
        if (inaccessible != null)
            reportInaccessibleMember(inaccessible, access);
        return null;
    }

    private MemberSymbol findDeclaredInaccessibleMember(Symbol owner, String name) {
        for (MethodSymbol method : table.findDeclaredMethod(owner, name)) {
            if (!isAccessible(method))
                return method;
        }
        for (FieldSymbol field : table.findDeclaredField(owner, name)) {
            if (!isAccessible(field))
                return field;
        }
        return null;
    }

    private Map<String, Symbol> memberTypeSubstitutions(
            Symbol receiverType, MemberSymbol member) {
        Map<String, Symbol> substitutions = new java.util.LinkedHashMap<>();
        ClassSymbol declaringClass = member.getDeclaringClass();
        if (declaringClass != null) {
            collectMemberTypeSubstitutions(
                    receiverType, declaringClass, substitutions, new java.util.LinkedHashSet<>());
        }
        return substitutions;
    }

    private boolean collectMemberTypeSubstitutions(
            Symbol receiverType,
            ClassSymbol declaringClass,
            Map<String, Symbol> substitutions,
            Set<ClassSymbol> visited) {
        if (receiverType == null)
            return false;
        if (receiverType.isTypeParameter()) {
            for (Symbol bound : receiverType.asTypeParameter().getBounds().values()) {
                if (collectMemberTypeSubstitutions(bound, declaringClass, substitutions, visited))
                    return true;
            }
            return false;
        }

        ClassSymbol base = table.getBaseClass(receiverType);
        if (base == null || !visited.add(base))
            return false;

        Map<String, Symbol> currentSubstitutions = new java.util.LinkedHashMap<>();
        if (receiverType.isParameterized()) {
            currentSubstitutions.putAll(receiverType.asParameterized().getTypeArguments());
        } else if (base == currentClass) {
            currentSubstitutions.putAll(base.getTypeParameters());
        }

        if (base == declaringClass) {
            substitutions.putAll(currentSubstitutions);
            visited.remove(base);
            return true;
        }

        for (SuperSymbol parent : base.getSupers().values()) {
            Symbol parentType = substituteType(parent.getType(), currentSubstitutions);
            if (collectMemberTypeSubstitutions(
                    parentType, declaringClass, substitutions, visited)) {
                visited.remove(base);
                return true;
            }
        }
        visited.remove(base);
        return false;
    }

    private MemberSymbol findAccessibleMember(Symbol owner, String name, Positioned access) {
        List<MethodSymbol> methods = table.findMethod(owner, name);
        for (MethodSymbol method : methods) {
            if (isAccessible(method))
                return method;
        }

        List<FieldSymbol> fields = table.findField(owner, name).stream()
                .filter(this::isAccessible)
                .toList();
        if (!fields.isEmpty())
            return chooseField(fields, access);

        List<FieldSymbol> inaccessibleFields = table.findField(owner, name);
        MemberSymbol inaccessible = !methods.isEmpty()
                ? methods.get(0)
                : !inaccessibleFields.isEmpty() ? inaccessibleFields.get(0) : null;
        if (inaccessible != null)
            reportInaccessibleMember(inaccessible, access);
        return null;
    }

    private FieldSymbol chooseField(List<FieldSymbol> fields, Positioned access) {
        List<FieldSymbol> mostSpecific = new ArrayList<>(fields);
        for (FieldSymbol candidate : fields) {
            ClassSymbol declaringClass = candidate.getDeclaringClass();
            if (declaringClass == null)
                continue;
            for (FieldSymbol other : fields) {
                if (candidate == other)
                    continue;
                ClassSymbol otherClass = other.getDeclaringClass();
                if (otherClass != null && otherClass != declaringClass
                        && table.isSubtype(otherClass, declaringClass)) {
                    mostSpecific.remove(candidate);
                    break;
                }
            }
        }

        if (mostSpecific.size() > 1) {
            ClassSymbol firstOwner = mostSpecific.get(0).getDeclaringClass();
            ClassSymbol secondOwner = mostSpecific.get(1).getDeclaringClass();
            if (firstOwner != null && secondOwner != null && firstOwner != secondOwner)
                reportAmbiguousMember(
                        mostSpecific.get(0).getName(), firstOwner, secondOwner, access);
        }
        return mostSpecific.get(0);
    }

    private MemberSymbol findInaccessibleMember(Symbol owner, String name) {
        for (MethodSymbol method : table.findMethod(owner, name)) {
            if (!isAccessible(method))
                return method;
        }
        for (FieldSymbol field : table.findField(owner, name)) {
            if (!isAccessible(field))
                return field;
        }
        return null;
    }

    private boolean isAccessible(MemberSymbol member) { return !member.hasModifier(Modifier.PRIVATE)
            || member.getDeclaringClass() == currentClass; }

    private void reportInaccessibleMember(MemberSymbol member, Positioned access) {
        if (access != null) {
            ClassSymbol declaringClass = member.getDeclaringClass();
            error(access, INACCESSIBLE_MEMBER.format(
                    member.getName(),
                    declaringClass != null ? declaringClass.getName() : "<global>"));
        }
    }

    private void reportAmbiguousMember(
            String name, ClassSymbol firstOwner, ClassSymbol secondOwner, Positioned access) {
        reportAmbiguousMember(
                name, firstOwner.getName(), secondOwner.getName(), access);
    }

    private void reportAmbiguousMember(
            String name, String firstCandidate, String secondCandidate, Positioned access) {
        error(access, AMBIGUOUS_MEMBER.format(
                name, firstCandidate, secondCandidate));
    }

    private List<Symbol> collectArgumentTypes(List<Expr> args) {
        List<Symbol> types = new java.util.ArrayList<>();
        if (args == null)
            return types;

        for (Expr arg : args) {
            SymbolResult result = expr(arg);
            if (isCallable(result)) {
                reportCallableAsValue(result.getRaw(), arg);
                types.add(null);
                continue;
            }
            types.add(typeValueOf(result));
        }
        return types;
    }

    private void checkArguments(
            List<Expr> args,
            List<Symbol> argumentTypes,
            CallableSymbol callable,
            Map<String, Symbol> substitutions,
            Positioned callSite) {
        if (args == null)
            args = List.of();

        List<ParameterSymbol> parameters =
                new ArrayList<>(callable.getParameters().values());
        for (int i = 0; i < args.size(); i++) {
            Symbol argType = i < argumentTypes.size() ? argumentTypes.get(i) : null;
            if (argType == null)
                continue;

            Expr arg = args.get(i);
            if (i >= parameters.size()) {
                error(arg, TOO_MANY_ARGUMENTS.format());
                return;
            }

            ParameterSymbol parameter = parameters.get(i);
            Symbol parameterType = substituteType(parameter.getType(), substitutions);
            if (parameterType != null && !table.isAssignable(argType, parameterType)) {
                error(arg, ARGUMENT_TYPE_MISMATCH.format(
                        typeName(argType), typeName(parameterType), parameter.getName()));
            }
        }

        for (int i = args.size(); i < parameters.size(); i++) {
            Positioned target = args.isEmpty() ? callSite : args.get(args.size() - 1);
            error(target, MISSING_ARGUMENT.format(parameters.get(i).getName()));
            break;
        }
    }

    @Override
    public SymbolResult visitOperatorExpr(OperatorExpr expr) {
        if (expr == null || expr.operands == null || expr.operands.isEmpty())
            return null;

        SymbolResult leftResult = expr(expr.operands.get(0));
        if (isCallable(leftResult)) {
            reportCallableAsValue(leftResult.getRaw(), expr.operands.get(0));
            return null;
        }
        Symbol leftType = typeValueOf(leftResult);
        if (leftType == null)
            return null;

        SymbolResult rightResult = null;
        Symbol rightType = null;
        if (expr.operands.size() > 1) {
            rightResult = expr(expr.operands.get(1));
            if (isCallable(rightResult)) {
                reportCallableAsValue(rightResult.getRaw(), expr.operands.get(1));
                return null;
            }
            rightType = typeValueOf(rightResult);
            if (rightType == null)
                return null;
        }

        SymbolResult operatorResult = findOperator(leftResult, rightResult, expr);
        if (operatorResult == null) {
            error(expr, UNRESOLVED_OPERATOR.format(
                    expr.operator != null ? expr.operator.lexeme : "?",
                    expr.operands.size()));
            return null;
        }

        Symbol resultType = operatorResult.getType();
        expr.symbol = resultType;
        if (expr.operator != null
                && "=".equals(expr.operator.lexeme)
                && rightResult != null
                && leftResult.getRaw() instanceof FieldSymbol target
                && target.isNonnull()
                && rightResult.isNullable()) {
            error(expr.operands.get(1), NULLABLE_VALUE_FOR_NONNULL.format(target.getName()));
        }
        return SymbolResult.of(
                operatorResult.getRaw(),
                resultType,
                operatorResult.getSubstitutions(),
                operatorResult.isNullable());
    }

    private SymbolResult findOperator(
            SymbolResult leftResult, SymbolResult rightResult, OperatorExpr expr) {
        Symbol leftType = typeValueOf(leftResult);
        Symbol rightType = typeValueOf(rightResult);
        if (leftType == null)
            return null;
        if (expr.operands.size() > 1 && rightType == null)
            return null;

        List<Symbol> memberArguments = expr.isInfix()
                ? List.of(rightType)
                : List.of();
        List<OperatorSymbol> memberCandidates = table.findOperator(
                leftType, expr.kind, expr.operator);
        Map<String, Symbol> memberSubstitutions =
                new java.util.LinkedHashMap<>(leftResult.getSubstitutions());
        if (leftType.isParameterized())
            memberSubstitutions.putAll(leftType.asParameterized().getTypeArguments());
        SymbolResult memberOperator = resolveCallableCall(
                memberCandidates, expr.typeArguments, memberArguments, expr, memberSubstitutions);
        if (memberOperator != null) {
            OperatorSymbol selected = memberOperator.getRaw().asOperator();
            if (selected != null && !isAccessible(selected))
                reportInaccessibleMember(selected, expr);
            return memberOperator;
        }

        List<Symbol> globalArguments = expr.operands.size() > 1
                ? List.of(leftType, rightType)
                : List.of(leftType);
        List<OperatorSymbol> globalCandidates = table.findOperator(expr.kind, expr.operator);
        SymbolResult globalOperator = resolveCallableCall(
                globalCandidates, expr.typeArguments, globalArguments, expr, Map.of());
        if (globalOperator != null)
            return globalOperator;

        if (expr.typeArguments != null) {
            if (!memberCandidates.isEmpty())
                return unresolvedCallableCall(
                        memberCandidates.get(0), expr.typeArguments, memberArguments,
                        expr, memberSubstitutions);
            if (!globalCandidates.isEmpty())
                return unresolvedCallableCall(
                        globalCandidates.get(0), expr.typeArguments, globalArguments,
                        expr, Map.of());
        }
        return null;
    }

    private String typeName(Symbol symbol) {
        if (symbol == null)
            return "<unknown>";
        return symbol.getName();
    }
}