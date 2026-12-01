// ./src/main/java/com/lang/analyzer/Analyzer.java
package com.lang.analyzer;

import static com.lang.analyzer.AnalyzingErrorCode.*;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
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

    public Analyzer(SymbolTable table, CompilationUnit unit) {
        this.table = table;
        this.unit = unit;
        this.scope = new SymbolScope("<global>");
    }

    public void analyze() {
        checkLinkedSymbols();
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
        List<OperatorSymbol> globalOperators = unit.getOperators().stream()
                .map(declaration -> declaration.symbol != null
                        ? declaration.symbol.asOperator()
                        : null)
                .filter(operator -> operator != null)
                .toList();
        checkGlobalOperators(globalOperators);
    }

    private void checkOverrides(ClassSymbol symbol) {
        for (MethodSymbol method : symbol.getDeclaredMethods()) {
            List<Symbol> parameterTypes = parameterTypes(method);
            if (parameterTypes == null)
                continue;

            for (ClassSymbol parent : symbol.getBaseSupers()) {
                MethodSymbol inherited = table.findMethod(
                        parent, method.getName(), parameterTypes);
                if (inherited == null || method.getType() == null || inherited.getType() == null)
                    continue;
                if (!table.isAssignable(method.getType(), inherited.getType())) {
                    error(method.node, INVALID_OVERRIDE.format(
                            method.getType().getName(),
                            method.getName(),
                            inherited.getType().getName()));
                }
                break;
            }
        }

        for (OperatorSymbol operator : symbol.getDeclaredOperators()) {
            List<Symbol> parameterTypes = parameterTypes(operator);
            if (parameterTypes == null)
                continue;

            for (ClassSymbol parent : symbol.getBaseSupers()) {
                OperatorSymbol inherited = table.findOperator(
                        parent, operator.getKind(), operator.getOperator(), parameterTypes);
                if (inherited == null || operator.getType() == null || inherited.getType() == null)
                    continue;
                if (!table.isAssignable(operator.getType(), inherited.getType())) {
                    error(operator.node, INVALID_OVERRIDE.format(
                            operator.getType().getName(),
                            operator.getName(),
                            inherited.getType().getName()));
                }
                break;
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

    private boolean ok(Node node) { return node != null && node.isComplete(); }

    private Symbol expr(Expr e) {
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
        Map<String, Symbol> substitutions = new java.util.LinkedHashMap<>();
        if (currentClass != null)
            substitutions.putAll(currentClass.getTypeParameters());
        if (currentCallable != null)
            substitutions.putAll(currentCallable.getTypeParameters());
        return table.resolve(type, substitutions, null);
    }

    private Symbol typeValueOf(Symbol s) {
        if (s == null)
            return null;
        if (s.isMethod() || s.isOperator())
            return null;
        return table.unwrap(s);
    }

    private boolean isCallable(Symbol s) { return s != null && (s.isMethod() || s.isOperator()); }

    private void reportCallableAsValue(Symbol raw, Positioned at) {
        if (raw == null || at == null)
            return;
        if (at instanceof Node node && !ok(node))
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
        if (p instanceof Node node && !ok(node))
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
            if (bound == null && ok(declaration))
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
        if (type == null && ok(declaration))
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
            Symbol raw = expr(declaration.value);
            if (isCallable(raw)) {
                reportCallableAsValue(raw, declaration.value);
                return null;
            }
            inferredType = typeValueOf(raw);
            if (inferredType != null && declaredType != null
                    && !table.isAssignable(inferredType, declaredType) && ok(declaration.value)) {
                error(declaration.value, INCOMPATIBLE_VARIABLE_INITIALIZER.format(
                        var.getName(),
                        typeName(inferredType),
                        typeName(declaredType)));
            }
        }

        Symbol effectiveType = declaredType != null ? declaredType : inferredType;
        if (effectiveType == null && ok(declaration)) { error(declaration, UNRESOLVED_VARIABLE_TYPE.format(var.getName())); }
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
            if (returnType == null && ok(declaration)) { error(declaration.type, UNRESOLVED_VARIABLE_TYPE.format(symbol.getName())); }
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
            if (t == null && ok(declaration.type)) { error(declaration.type, UNRESOLVED_PARAMETER_TYPE.format(param.getName())); }
        }

        if (declaration.init != null) {
            Symbol raw = expr(declaration.init);
            if (isCallable(raw)) {
                reportCallableAsValue(raw, declaration.init);
                return null;
            }
            Symbol initType = typeValueOf(raw);
            Symbol declaredType = param.getType();
            if (initType != null && declaredType != null
                    && !table.isAssignable(initType, declaredType) && ok(declaration.init)) {
                error(declaration.init, INCOMPATIBLE_PARAMETER_INITIALIZER.format(
                        param.getName(),
                        typeName(initType),
                        typeName(declaredType)));
            }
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

        Symbol result = expr(s.expression);

        // `fun;` ou `this.fun;` sem chamada — resultado é callee puro.
        if (isCallable(result) && ok(s)) { reportCallableAsValue(result, s.expression); }
        return null;
    }

    @Override
    public Void visitLetStmt(LetStmt s) {
        if (s == null)
            return null;

        s.scope = scope;

        Symbol declaredType = s.type != null ? typeOf(s.type) : null;
        if (s.type != null && declaredType == null && ok(s.type)) { error(s.type, UNRESOLVED_VARIABLE_TYPE.format(s.name.source)); }

        Symbol inferredType = null;
        if (s.value != null) {
            Symbol raw = expr(s.value);
            if (isCallable(raw)) {
                reportCallableAsValue(raw, s.value);
                return null;
            }
            inferredType = typeValueOf(raw);
            if (inferredType != null && declaredType != null
                    && !table.isAssignable(inferredType, declaredType) && ok(s.value)) {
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

        Symbol condType = s.condition != null ? expr(s.condition) : null;
        if (condType != null && !table.isBool(condType) && !table.isAny(condType) && ok(s.condition)) {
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

        Symbol condType = s.condition != null ? expr(s.condition) : null;
        if (condType != null && !table.isBool(condType) && !table.isAny(condType) && ok(s.condition)) {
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
            if (expected != null && !table.isVoid(expected) && !table.isAny(expected) && ok(s)) {
                error(s, RETURN_TYPE_MISMATCH.format("Void", typeName(expected)));
            }
            return null;
        }

        Symbol raw = expr(s.value);
        if (isCallable(raw)) {
            reportCallableAsValue(raw, s.value);
            return null;
        }

        Symbol actual = typeValueOf(raw);
        if (actual == null)
            return null;

        if (expected != null && !table.isAssignable(actual, expected) && ok(s.value)) {
            error(s.value, RETURN_TYPE_MISMATCH.format(typeName(actual), typeName(expected)));
        }
        return null;
    }

    // ---------------------------------------------------------------------
    // Expressões
    // ---------------------------------------------------------------------

    @Override
    public Symbol visitLiteralExpr(LiteralExpr expr) {
        if (expr == null || expr.value == null)
            return null;
        String typeName = expr.getTypeName();
        if (typeName == null)
            return table.getAny();

        Symbol sym = table.getClass(typeName);
        expr.symbol = sym;
        return sym;
    }

    @Override
    public Symbol visitRefExpr(RefExpr expr) {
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
        if (symbol == null)
            symbol = table.getClass(expr.name.source);

        if (symbol == null) {
            if (ok(expr)) { error(expr, UNRESOLVED_SYMBOL.format(expr.name.source)); }
            return null;
        }

        expr.symbol = symbol;
        return symbol;
    }

    @Override
    public Symbol visitParenthesizedExpr(ParenthesizedExpr expr) {
        if (expr == null || expr.inner == null)
            return null;
        Symbol innerType = expr(expr.inner);
        expr.symbol = innerType;
        return innerType;
    }

    @Override
    public Symbol visitMemberExpr(MemberExpr expr) {
        if (expr == null || expr.object == null)
            return null;

        Symbol objectSymbol = expr(expr.object);
        if (objectSymbol == null)
            return null;

        Symbol objectType = typeValueOf(objectSymbol);
        ClassSymbol base = table.getBaseClass(objectType);
        Symbol owner = base != null ? base : objectType;

        if (base == null && (objectType == null || !objectType.isTypeParameter())) {
            if (ok(expr) && !isGhostName(expr.name)) { error(expr, MEMBER_ACCESS_ON_NON_CLASS.format(typeName(objectType))); }
            return null;
        }

        if (!ok(expr) || isGhostName(expr.name)) {
            expr.symbol = owner;
            return owner;
        }

        MemberSymbol member = findAccessibleMember(owner, expr.name.source, expr);
        if (member == null) {
            if (findInaccessibleMember(owner, expr.name.source) == null)
                error(expr, UNRESOLVED_MEMBER.format(expr.name.source, owner.getName()));
            return null;
        }

        expr.symbol = member;
        return member;
    }

    @Override
    public Symbol visitCallExpr(CallExpr expr) {
        if (expr == null || expr.callee == null)
            return null;

        Symbol calleeSymbol = expr(expr.callee);
        if (calleeSymbol == null)
            return null;

        CallableSymbol callable = calleeSymbol.asCallable();
        if (callable == null) {
            ClassSymbol ctor = calleeSymbol.asClass();
            if (ctor != null) {
                analyzeArguments(expr.arguments, ctor.getParameters(), expr);
                expr.symbol = ctor;
                return ctor;
            }
            if (ok(expr)) { error(expr, NOT_CALLABLE.format(typeName(calleeSymbol))); }
            return null;
        }

        if (callable.isMethod()) {
            List<Symbol> argumentTypes = collectArgumentTypes(expr.arguments);
            Symbol owner = methodOwner(expr.callee);
            if (owner != null) {
                List<MethodSymbol> candidates = table.findMethod(owner, callable.getName());
                MethodSymbol method = table.findMethod(candidates, argumentTypes);
                if (method != null) {
                    if (!isAccessible(method))
                        reportInaccessibleMember(method, expr.callee);
                    callable = method;
                    expr.callee.symbol = method;
                }
            }
            checkArguments(expr.arguments, argumentTypes, callable.getParameters(), expr);
            expr.symbol = callable.getType();
            return callable.getType();
        }

        analyzeArguments(expr.arguments, callable.getParameters(), expr);
        expr.symbol = callable.getType();
        return callable.getType();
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

    private MemberSymbol findAccessibleMember(Symbol owner, String name, Positioned access) {
        List<MethodSymbol> methods = table.findMethod(owner, name);
        for (MethodSymbol method : methods) {
            if (isAccessible(method))
                return method;
        }

        FieldSymbol field = table.findField(owner, name);
        if (field != null && isAccessible(field))
            return field;

        MemberSymbol inaccessible = !methods.isEmpty() ? methods.get(0) : field;
        if (inaccessible != null)
            reportInaccessibleMember(inaccessible, access);
        return null;
    }

    private MemberSymbol findInaccessibleMember(Symbol owner, String name) {
        for (MethodSymbol method : table.findMethod(owner, name)) {
            if (!isAccessible(method))
                return method;
        }
        FieldSymbol field = table.findField(owner, name);
        return field != null && !isAccessible(field) ? field : null;
    }

    private boolean isAccessible(MemberSymbol member) { return !member.hasModifier(Modifier.PRIVATE)
            || member.getDeclaringClass() == currentClass; }

    private void reportInaccessibleMember(MemberSymbol member, Positioned access) {
        if (access instanceof Node node && ok(node)) {
            ClassSymbol declaringClass = member.getDeclaringClass();
            error(access, INACCESSIBLE_MEMBER.format(
                    member.getName(),
                    declaringClass != null ? declaringClass.getName() : "<global>"));
        }
    }

    private List<Symbol> collectArgumentTypes(List<Expr> args) {
        List<Symbol> types = new java.util.ArrayList<>();
        if (args == null)
            return types;

        for (Expr arg : args) {
            Symbol raw = expr(arg);
            if (isCallable(raw)) {
                reportCallableAsValue(raw, arg);
                types.add(null);
                continue;
            }
            types.add(typeValueOf(raw));
        }
        return types;
    }

    private void checkArguments(
            List<Expr> args,
            List<Symbol> argumentTypes,
            Map<String, ParameterSymbol> params,
            Positioned callSite) {
        if (args == null)
            args = List.of();

        Iterator<Map.Entry<String, ParameterSymbol>> it = params.entrySet().iterator();
        for (int i = 0; i < args.size(); i++) {
            Symbol argType = i < argumentTypes.size() ? argumentTypes.get(i) : null;
            if (argType == null)
                continue;

            Expr arg = args.get(i);
            if (!it.hasNext()) {
                if (ok(arg))
                    error(arg, TOO_MANY_ARGUMENTS.format());
                return;
            }

            ParameterSymbol parameter = it.next().getValue();
            Symbol parameterType = parameter.getType();
            if (parameterType != null && !table.isAssignable(argType, parameterType) && ok(arg)) {
                error(arg, ARGUMENT_TYPE_MISMATCH.format(
                        typeName(argType), typeName(parameterType), parameter.getName()));
            }
        }

        while (it.hasNext()) {
            ParameterSymbol parameter = it.next().getValue();
            if (!parameter.hasInit()) {
                Positioned target = args.isEmpty() ? callSite : args.get(args.size() - 1);
                error(target, MISSING_ARGUMENT.format(parameter.getName()));
                break;
            }
        }
    }

    private void analyzeArguments(List<Expr> args, Map<String, ParameterSymbol> params, Positioned callSite) {
        if (args == null)
            args = List.of();

        Iterator<Map.Entry<String, ParameterSymbol>> it = params.entrySet().iterator();

        for (Expr arg : args) {
            Symbol argRaw = expr(arg);
            if (isCallable(argRaw)) {
                reportCallableAsValue(argRaw, arg);
                continue;
            }
            Symbol argType = typeValueOf(argRaw);
            if (argType == null)
                continue;

            if (!it.hasNext()) {
                if (ok(arg))
                    error(arg, TOO_MANY_ARGUMENTS.format());
                return;
            }

            ParameterSymbol p = it.next().getValue();
            Symbol paramType = p.getType();
            if (paramType != null && !table.isAssignable(argType, paramType) && ok(arg)) {
                error(arg, ARGUMENT_TYPE_MISMATCH.format(
                        typeName(argType), typeName(paramType), p.getName()));
            }
        }

        while (it.hasNext()) {
            ParameterSymbol p = it.next().getValue();
            if (!p.hasInit()) {
                Positioned target = args.isEmpty() ? callSite : args.get(args.size() - 1);
                error(target, MISSING_ARGUMENT.format(p.getName()));
                break;
            }
        }
    }

    @Override
    public Symbol visitOperatorExpr(OperatorExpr expr) {
        if (expr == null || expr.operands == null || expr.operands.isEmpty())
            return null;

        Symbol leftRaw = expr(expr.operands.get(0));
        if (isCallable(leftRaw)) {
            reportCallableAsValue(leftRaw, expr.operands.get(0));
            return null;
        }
        Symbol leftType = typeValueOf(leftRaw);
        if (leftType == null)
            return null;

        Symbol rightRaw = null;
        Symbol rightType = null;
        if (expr.operands.size() > 1) {
            rightRaw = expr(expr.operands.get(1));
            if (isCallable(rightRaw)) {
                reportCallableAsValue(rightRaw, expr.operands.get(1));
                return null;
            }
            rightType = typeValueOf(rightRaw);
            if (rightType == null)
                return null;
        }

        OperatorSymbol op = findOperator(leftType, rightType, expr);
        if (op == null) {
            if (ok(expr)) { error(expr, UNRESOLVED_OPERATOR.format(
                    expr.operator != null ? expr.operator.lexeme : "?",
                    expr.operands.size())); }
            return null;
        }

        Symbol resultType = op.getType();
        expr.symbol = resultType;
        return resultType;
    }

    private OperatorSymbol findOperator(Symbol leftType, Symbol rightType, OperatorExpr expr) {
        if (leftType == null)
            return null;
        if (expr.operands.size() > 1 && rightType == null)
            return null;

        List<Symbol> memberArguments = expr.isInfix()
                ? List.of(rightType)
                : List.of();
        List<OperatorSymbol> memberCandidates = table.findOperator(
                leftType, expr.kind, expr.operator);
        OperatorSymbol memberOperator = table.findOperator(memberCandidates, memberArguments);
        if (memberOperator != null) {
            if (!isAccessible(memberOperator))
                reportInaccessibleMember(memberOperator, expr);
            return memberOperator;
        }

        List<Symbol> globalArguments = expr.operands.size() > 1
                ? List.of(leftType, rightType)
                : List.of(leftType);
        return table.findOperator(expr.kind, expr.operator, globalArguments);
    }

    private String typeName(Symbol symbol) {
        if (symbol == null)
            return "<unknown>";
        return symbol.getName();
    }
}