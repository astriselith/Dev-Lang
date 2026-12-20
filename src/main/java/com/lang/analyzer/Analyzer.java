package com.lang.analyzer;

import static com.lang.analyzer.AnalyzingErrorCode.*;

import java.util.ArrayList;
import java.util.List;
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
    private int loopDepth;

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
        checkCircularInheritance();
        for (ClassDecl declaration : unit.getClasses()) {
            if (declaration.symbol == null || !declaration.symbol.isClass())
                continue;
            ClassSymbol symbol = declaration.symbol.asClass();
            checkNullabilityInheritance(symbol);
            checkRedundantSupers(declaration, symbol);
            checkOverrides(symbol);
            checkAmbiguousFields(symbol);
            checkAmbiguousMethods(symbol);
            checkAmbiguousOperators(symbol);
            checkDuplicatedMethods(symbol);
            checkDuplicatedFields(symbol);
            checkFieldShadowing(symbol);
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

    private void checkAmbiguousFields(ClassSymbol symbol) {
        List<ClassSymbol> parents = symbol.getBaseSupers();
        Set<String> reported = new java.util.LinkedHashSet<>();
        for (int i = 0; i < parents.size(); i++) {
            List<FieldSymbol> leftFields = declaredFieldsInHierarchy(parents.get(i));
            for (int j = i + 1; j < parents.size(); j++) {
                List<FieldSymbol> rightFields = declaredFieldsInHierarchy(parents.get(j));
                for (FieldSymbol left : leftFields) {
                    if (hasDeclaredField(symbol, left.getName()))
                        continue;
                    for (FieldSymbol right : rightFields) {
                        if (!left.getName().equals(right.getName())
                                || left == right
                                || !isAmbiguousOwners(
                                        left.getDeclaringClass(), right.getDeclaringClass())
                                || !isAccessible(left)
                                || !isAccessible(right))
                            continue;

                        String key = left.getName() + ":" + ownerPairKey(left, right);
                        if (reported.add(key)) {
                            reportAmbiguousClassMember(
                                    symbol, left.getName(),
                                    left.getDeclaringClass(), right.getDeclaringClass());
                        }
                    }
                }
            }
        }
    }

    private void checkAmbiguousMethods(ClassSymbol symbol) {
        List<ClassSymbol> parents = symbol.getBaseSupers();
        Set<String> reported = new java.util.LinkedHashSet<>();
        for (int i = 0; i < parents.size(); i++) {
            List<MethodSymbol> leftMethods = declaredMethodsInHierarchy(parents.get(i));
            for (int j = i + 1; j < parents.size(); j++) {
                List<MethodSymbol> rightMethods = declaredMethodsInHierarchy(parents.get(j));
                for (MethodSymbol left : leftMethods) {
                    for (MethodSymbol right : rightMethods) {
                        if (!left.getName().equals(right.getName())
                                || hasDeclaredMethod(symbol, left)
                                || left == right
                                || !isAmbiguousOwners(
                                        left.getDeclaringClass(), right.getDeclaringClass())
                                || !isAccessible(left)
                                || !isAccessible(right))
                            continue;

                        String key = left.getName() + ":" + ownerPairKey(left, right);
                        if (reported.add(key)) {
                            reportAmbiguousClassMember(
                                    symbol, left.getName(),
                                    callableDescription(left), callableDescription(right));
                        }
                    }
                }
            }
        }
    }

    private void checkAmbiguousOperators(ClassSymbol symbol) {
        List<ClassSymbol> parents = symbol.getBaseSupers();
        Set<String> reported = new java.util.LinkedHashSet<>();
        for (int i = 0; i < parents.size(); i++) {
            List<OperatorSymbol> leftOperators = declaredOperatorsInHierarchy(parents.get(i));
            for (int j = i + 1; j < parents.size(); j++) {
                List<OperatorSymbol> rightOperators =
                        declaredOperatorsInHierarchy(parents.get(j));
                for (OperatorSymbol left : leftOperators) {
                    for (OperatorSymbol right : rightOperators) {
                        if (left.getKind() != right.getKind()
                                || !left.getLexeme().equals(right.getLexeme())
                                || hasDeclaredOperator(symbol, left)
                                || left == right
                                || !isAmbiguousOwners(
                                        left.getDeclaringClass(), right.getDeclaringClass())
                                || !isAccessible(left)
                                || !isAccessible(right))
                            continue;

                        String key = left.getKind() + ":" + left.getLexeme()
                                + ":" + ownerPairKey(left, right);
                        if (reported.add(key)) {
                            reportAmbiguousClassMember(
                                    symbol, left.getName(),
                                    callableDescription(left), callableDescription(right));
                        }
                    }
                }
            }
        }
    }

    private List<FieldSymbol> declaredFieldsInHierarchy(ClassSymbol root) {
        List<FieldSymbol> fields = new ArrayList<>();
        for (ClassSymbol cls : classHierarchy(root))
            fields.addAll(cls.getDeclaredFields());
        return fields.stream()
                .filter(candidate -> fields.stream().noneMatch(other ->
                        other != candidate
                                && other.getName().equals(candidate.getName())
                                && hidesInheritedMember(other, candidate)))
                .toList();
    }

    private List<MethodSymbol> declaredMethodsInHierarchy(ClassSymbol root) {
        List<MethodSymbol> methods = new ArrayList<>();
        for (ClassSymbol cls : classHierarchy(root))
            methods.addAll(cls.getDeclaredMethods());
        return methods.stream()
                .filter(candidate -> methods.stream().noneMatch(other ->
                        other != candidate
                                && other.getName().equals(candidate.getName())
                                && hidesInheritedMember(other, candidate)))
                .toList();
    }

    private List<OperatorSymbol> declaredOperatorsInHierarchy(ClassSymbol root) {
        List<OperatorSymbol> operators = new ArrayList<>();
        for (ClassSymbol cls : classHierarchy(root))
            operators.addAll(cls.getDeclaredOperators());
        return operators.stream()
                .filter(candidate -> operators.stream().noneMatch(other ->
                        other != candidate
                                && other.getKind() == candidate.getKind()
                                && other.getLexeme().equals(candidate.getLexeme())
                                && hidesInheritedMember(other, candidate)))
                .toList();
    }

    private boolean hidesInheritedMember(MemberSymbol visible, MemberSymbol inherited) {
        ClassSymbol visibleOwner = visible.getDeclaringClass();
        ClassSymbol inheritedOwner = inherited.getDeclaringClass();
        return visibleOwner != null && inheritedOwner != null
                && visibleOwner != inheritedOwner
                && table.isSubtype(visibleOwner, inheritedOwner);
    }

    private List<ClassSymbol> classHierarchy(ClassSymbol root) {
        List<ClassSymbol> hierarchy = new ArrayList<>();
        Set<ClassSymbol> seen = new java.util.LinkedHashSet<>();
        collectClassHierarchy(root, hierarchy, seen);
        return hierarchy;
    }

    private void collectClassHierarchy(
            ClassSymbol symbol, List<ClassSymbol> hierarchy, Set<ClassSymbol> seen) {
        if (symbol == null || !seen.add(symbol))
            return;
        hierarchy.add(symbol);
        for (ClassSymbol parent : symbol.getBaseSupers())
            collectClassHierarchy(parent, hierarchy, seen);
    }

    private boolean hasDeclaredField(ClassSymbol symbol, String name) {
        return symbol.getDeclaredFields().stream()
                .anyMatch(field -> field.getName().equals(name));
    }

    private boolean hasDeclaredMethod(ClassSymbol symbol, MethodSymbol candidate) {
        return symbol.getDeclaredMethods().stream()
                .anyMatch(method -> method.getName().equals(candidate.getName()));
    }

    private boolean hasDeclaredOperator(ClassSymbol symbol, OperatorSymbol candidate) {
        return symbol.getDeclaredOperators().stream()
                .anyMatch(operator -> operator.getKind() == candidate.getKind()
                        && operator.getLexeme().equals(candidate.getLexeme()));
    }

    private boolean isAmbiguousOwners(ClassSymbol first, ClassSymbol second) {
        return first != null && second != null && first != second
                && !table.isSubtype(first, second)
                && !table.isSubtype(second, first);
    }

    private String ownerPairKey(MemberSymbol first, MemberSymbol second) {
        String firstOwner = first.getDeclaringClass().getName();
        String secondOwner = second.getDeclaringClass().getName();
        return firstOwner.compareTo(secondOwner) < 0
                ? firstOwner + ":" + secondOwner
                : secondOwner + ":" + firstOwner;
    }

    private String callableDescription(CallableSymbol callable) {
        ClassSymbol owner = callable.getDeclaringClass();
        return (owner != null ? owner.getName() : "<global>") + "("
                + String.join(", ", parameterTypes(callable).stream()
                        .map(this::typeName).toList())
                + ")";
    }

    private void reportAmbiguousClassMember(
            ClassSymbol symbol, String name, ClassSymbol firstOwner, ClassSymbol secondOwner) {
        reportAmbiguousClassMember(
                symbol, name, firstOwner.getName(), secondOwner.getName());
    }

    private void reportAmbiguousClassMember(
            ClassSymbol symbol, String name, String firstCandidate, String secondCandidate) {
        error(symbol.node, AMBIGUOUS_MEMBER.format(name, firstCandidate, secondCandidate));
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
                        .anyMatch(previous -> previous.getName().equals(method.getName()));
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

    private void checkCircularInheritance() {
        java.util.Map<ClassSymbol, Integer> states = new java.util.IdentityHashMap<>();
        Set<ClassSymbol> reported = java.util.Collections.newSetFromMap(
                new java.util.IdentityHashMap<>());
        for (ClassDecl declaration : unit.getClasses()) {
            if (declaration.symbol != null && declaration.symbol.isClass())
                visitInheritance(declaration.symbol.asClass(), states, reported);
        }
    }

    private void visitInheritance(
            ClassSymbol symbol,
            java.util.Map<ClassSymbol, Integer> states,
            Set<ClassSymbol> reported) {
        Integer state = states.get(symbol);
        if (state != null) {
            if (state == 1 && reported.add(symbol)) {
                error(symbol.node, CIRCULAR_INHERITANCE.format(
                        symbol.getName(), symbol.getName()));
            }
            return;
        }

        states.put(symbol, 1);
        for (ClassSymbol parent : symbol.getBaseSupers()) {
            Integer parentState = states.get(parent);
            if (parentState != null && parentState == 1) {
                if (reported.add(symbol)) {
                    error(symbol.node, CIRCULAR_INHERITANCE.format(
                            symbol.getName(), parent.getName()));
                }
            } else if (parentState == null) {
                visitInheritance(parent, states, reported);
            }
        }
        states.put(symbol, 2);
    }

    private void checkRedundantSupers(ClassDecl declaration, ClassSymbol symbol) {
        if (declaration.supers == null || declaration.supers.size() < 2)
            return;

        List<SuperDecl> supers = declaration.supers;
        for (int i = 0; i < supers.size(); i++) {
            SuperDecl firstDecl = supers.get(i);
            if (firstDecl == null || firstDecl.symbol == null)
                continue;
            Symbol firstType = firstDecl.symbol.asSuper().getType();
            ClassSymbol first = table.getBaseClass(firstType);
            if (first == null)
                continue;

            for (int j = 0; j < supers.size(); j++) {
                if (i == j)
                    continue;
                SuperDecl secondDecl = supers.get(j);
                if (secondDecl == null || secondDecl.symbol == null)
                    continue;
                Symbol secondType = secondDecl.symbol.asSuper().getType();
                ClassSymbol second = table.getBaseClass(secondType);
                if (second == null || first == second)
                    continue;

                // If first inherits second, declaring second directly is redundant.
                if (table.isSubtype(first, second)
                        && !table.isSubtype(second, first)) {
                    warning(secondDecl, REDUNDANT_SUPERCLASS.format(
                            second.getName(), first.getName()));
                }
            }
        }
    }

    private void checkNullabilityInheritance(ClassSymbol symbol) {
        if (!symbol.hasModifier(Modifier.NULLABLE))
            return;
        for (ClassSymbol parent : symbol.getBaseSupers()) {
            if (!table.isNullable(parent)) {
                error(symbol.node, NULLABLE_CLASS_EXTENDS_NONNULL.format(
                        symbol.getName(), parent.getName()));
                return;
            }
        }
    }

    private void checkOverrides(ClassSymbol symbol) {
        for (MethodSymbol method : symbol.getDeclaredMethods()) {
            List<Symbol> parameterTypes = parameterTypes(method);
            if (parameterTypes == null)
                continue;

            Set<MethodSymbol> checkedInherited = new java.util.LinkedHashSet<>();
            for (ClassSymbol parent : symbol.getBaseSupers()) {
                List<MethodSymbol> inheritedByName = table.findMethod(parent, method.getName());
                for (MethodSymbol inherited : inheritedByName) {
                    if (!checkedInherited.add(inherited) || !isOverridable(inherited))
                        continue;
                    if (!matchesOverrideSignature(method, inherited, callableSubstitutions(symbol, inherited, new ArrayList<>(), new java.util.LinkedHashSet<>()))) {
                        error(method.node, INVALID_OVERRIDE_SIGNATURE.format(method.getName()));
                        continue;
                    }
                    checkOverrideModifiers(method, inherited, callableSubstitutions(symbol, inherited, new ArrayList<>(), new java.util.LinkedHashSet<>()));
                    checkOverrideReturnType(method, inherited, callableSubstitutions(symbol, inherited, new ArrayList<>(), new java.util.LinkedHashSet<>()));
                }
            }
        }

        for (OperatorSymbol operator : symbol.getDeclaredOperators()) {
            List<Symbol> parameterTypes = parameterTypes(operator);
            if (parameterTypes == null)
                continue;

            Set<OperatorSymbol> checkedInherited = new java.util.LinkedHashSet<>();
            for (ClassSymbol parent : symbol.getBaseSupers()) {
                List<OperatorSymbol> inheritedByOperator = table.findOperator(
                        parent, operator.getKind(), operator.getOperator());
                for (OperatorSymbol inherited : inheritedByOperator) {
                    if (!checkedInherited.add(inherited) || !isOverridable(inherited))
                        continue;
                    if (!matchesOverrideSignature(operator, inherited, callableSubstitutions(symbol, inherited, new ArrayList<>(), new java.util.LinkedHashSet<>()))) {
                        error(operator.node, INVALID_OVERRIDE_SIGNATURE.format(operator.getName()));
                        continue;
                    }
                    checkOverrideModifiers(operator, inherited, callableSubstitutions(symbol, inherited, new ArrayList<>(), new java.util.LinkedHashSet<>()));
                    checkOverrideReturnType(operator, inherited, callableSubstitutions(symbol, inherited, new ArrayList<>(), new java.util.LinkedHashSet<>()));
                }
            }
        }
    }

    private boolean matchesOverrideSignature(
            CallableSymbol overriding, CallableSymbol inherited, List<Symbol> substitutions) {
        List<Symbol> overridingTypes = parameterTypes(overriding);
        List<Symbol> inheritedTypes = substitutedParameterTypes(inherited, substitutions);
        if (overridingTypes == null || inheritedTypes == null
                || overridingTypes.size() != inheritedTypes.size())
            return false;

        boolean exact = true;
        for (int i = 0; i < overridingTypes.size(); i++) {
            if (!table.isSametype(overridingTypes.get(i), inheritedTypes.get(i))) {
                exact = false;
                break;
            }
        }
        if (exact)
            return true;

        for (int i = 0; i < overridingTypes.size(); i++) {
            if (!table.isAssignable(overridingTypes.get(i), inheritedTypes.get(i)))
                return false;
        }
        return true;
    }

    private boolean isOverridable(MemberSymbol inherited) {
        // Private members are not inherited as override contracts.
        return !table.isPrivate(inherited);
    }

    private void checkOverrideModifiers(
            CallableSymbol overriding, CallableSymbol inherited, List<Symbol> substitutions) {
        if (table.isPublic(inherited) && !table.isPublic(overriding)) {
            error(overriding.node, INVALID_OVERRIDE_VISIBILITY.format(
                    overriding.getName()));
        }

        // Compare effective return nullability, combining callable and return-type modifiers.
        if (!isNullableReturn(inherited, substitutions) && isNullableReturn(overriding, null)) {
            error(overriding.node, INVALID_OVERRIDE_NULLABILITY.format(
                    overriding.getName()));
        }
    }

    private boolean isNullableReturn(CallableSymbol callable, List<Symbol> substitutions) {
        Symbol returnType = callable.getType();
        if (returnType == null)
            return table.isNullable(callable);
        if (substitutions != null)
            returnType = substituteType(returnType, substitutions);
        return table.isNullable(callable) && table.isNullable(returnType);
    }

    private void checkOverrideReturnType(
            CallableSymbol overriding, CallableSymbol inherited, List<Symbol> substitutions) {
        Symbol returnType = overriding.getType();
        Symbol inheritedReturnType = inherited.getType();
        if (substitutions != null)
            inheritedReturnType = substituteType(inheritedReturnType, substitutions);
        if (returnType == null || inheritedReturnType == null)
            return;

        if (!table.isAssignable(returnType, inheritedReturnType)) {
            error(overriding.node, INVALID_OVERRIDE.format(
                    returnType.getName(),
                    overriding.getName(),
                    inheritedReturnType.getName()));
        }
    }

    private void checkDuplicatedMethods(ClassSymbol symbol) {
        List<MethodSymbol> methods = symbol.getDeclaredMethods();
        for (int i = 0; i < methods.size(); i++) {
            MethodSymbol method = methods.get(i);
            for (int j = 0; j < i; j++) {
                MethodSymbol previous = methods.get(j);
                if (method.getName().equals(previous.getName())) {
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
                && operator.getLexeme().equals(previous.getLexeme());
    }

    private void reportDuplicatedOperator(OperatorSymbol operator, String scopeName) {
        error(operator.node, DUPLICATED_OPERATOR.format(operator.getName(), scopeName));
    }

    private List<Symbol> parameterTypes(CallableSymbol callable) {
        List<Symbol> types = new ArrayList<>();
        for (ParameterSymbol parameter : callable.getParameters()) {
            Symbol type = parameter.getType();
            if (type == null)
                return null;
            types.add(type);
        }
        return types;
    }

    private List<Symbol> substitutedParameterTypes(
            CallableSymbol callable, List<Symbol> substitutions) {
        List<Symbol> types = parameterTypes(callable);
        if (types == null || substitutions == null || substitutions.isEmpty())
            return types;
        List<Symbol> resolved = new ArrayList<>(types.size());
        for (Symbol type : types)
            resolved.add(substituteType(type, substitutions));
        return resolved;
    }

    private List<Symbol> callableSubstitutions(
            ClassSymbol current, CallableSymbol target, List<Symbol> substitutions,
            Set<ClassSymbol> visiting) {
        if (current.getDeclaredMethods().contains(target)
                || current.getDeclaredOperators().contains(target))
            return substitutions;
        if (!visiting.add(current))
            return null;
        try {
            for (SuperSymbol superSymbol : current.getSupers()) {
                Symbol superType = superSymbol.getType();
                if (superType == null)
                    continue;
                ClassSymbol parent;
                List<Symbol> arguments;
                if (superType.isParameterized()) {
                    ParameterizedSymbol parameterized = superType.asParameterized();
                    parent = parameterized.getBase();
                    arguments = parameterized.getTypeArguments();
                } else if (superType.isClass()) {
                    parent = superType.asClass();
                    arguments = new ArrayList<>();
                } else {
                    continue;
                }
                List<Symbol> next = new ArrayList<>(substitutions);
                List<TypeParameterSymbol> parameters = parent.getTypeParameters();
                if (parameters.size() == arguments.size()) {
                    for (int i = 0; i < parameters.size(); i++) {
                        Symbol argument = substituteType(arguments.get(i), substitutions);
                        table.putSubstitution(next, parameters.get(i), argument);
                    }
                }
                List<Symbol> found = callableSubstitutions(parent, target, next, visiting);
                if (found != null)
                    return found;
            }
            return null;
        } finally {
            visiting.remove(current);
        }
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

    private List<Symbol> typeSubstitutions() {
        List<Symbol> substitutions = new ArrayList<>();
        if (currentClass != null)
            table.putTypeParameters(substitutions, currentClass.getTypeParameters());
        if (currentCallable != null)
            table.putTypeParameters(substitutions, currentCallable.getTypeParameters());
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

    private Symbol substituteType(Symbol type, List<Symbol> substitutions) {
        return substituteType(type, substitutions, new java.util.LinkedHashSet<>());
    }

    private Symbol substituteType(
            Symbol type, List<Symbol> substitutions, Set<String> resolving) {
        if (type == null || substitutions == null || substitutions.isEmpty())
            return type;
        if (type.isTypeParameter()) {
            String name = type.getName();
            Symbol replacement = table.getSubstitution(substitutions, name);
            if (replacement == null || replacement == type || !resolving.add(name))
                return type;
            return substituteType(replacement, substitutions, resolving);
        }
        if (!type.isParameterized())
            return type;

        ParameterizedSymbol parameterized = type.asParameterized();
        List<Symbol> arguments = new ArrayList<>();
        boolean changed = false;
        for (Symbol argument : parameterized.getTypeArguments()) {
            Symbol substituted = substituteType(argument, substitutions,
                    new java.util.LinkedHashSet<>(resolving));
            arguments.add(substituted);
            changed |= substituted != argument;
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

    private void warning(Positioned p, String message) {
        if (p == null)
            return;
        unit.addDiagnostic(TAG, Diagnostic.warning(p.getPosition(), message));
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
        for (Symbol bound : tp.getBounds()) {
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
        if (type == null) {
            error(declaration, UNRESOLVED_SUPER.format(sup.getName()));
            return null;
        }

        ClassSymbol base = table.getBaseClass(type);
        if (base == null)
            return null;

        List<Symbol> substitutions = new ArrayList<>();
        if (type.isParameterized()) {
            table.putTypeArguments(
                    substitutions, base.getTypeParameters(),
                    type.asParameterized().getTypeArguments());
        } else {
            table.putTypeParameters(substitutions, base.getTypeParameters());
        }

        List<Symbol> argumentTypes = collectArgumentTypes(declaration.arguments);
        checkArguments(
                declaration.arguments, argumentTypes, base, substitutions, declaration);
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
            if (table.isNonnull(var) && result != null && result.isNullable()) {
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
        int previousLoopDepth = loopDepth;

        currentCallable = symbol;
        scope = new SymbolScope("<callable " + symbol.getName() + ">");
        loopDepth = 0;

        try {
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
        } finally {
            loopDepth = previousLoopDepth;
            currentCallable = previousCallable;
            scope = previousScope;
        }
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

        if (s.body != null) {
            loopDepth++;
            try {
                stmt(s.body);
            } finally {
                loopDepth--;
            }
        }
        return null;
    }

    @Override
    public Void visitBreakStmt(BreakStmt s) {
        if (s != null && loopDepth == 0)
            error(s, BREAK_OUTSIDE_LOOP.format());
        return null;
    }

    @Override
    public Void visitContinueStmt(ContinueStmt s) {
        if (s != null && loopDepth == 0)
            error(s, CONTINUE_OUTSIDE_LOOP.format());
        return null;
    }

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

        if (currentCallable != null && table.isNonnull(currentCallable) && result.isNullable()) {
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
        return SymbolResult.of(sym, sym, List.of(), expr.isNull());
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
        List<Symbol> substitutions = typeSubstitutions();
        Symbol type = isCallable(symbol)
                ? null
                : substituteType(table.unwrap(symbol) != null ? table.unwrap(symbol) : symbol,
                        substitutions);
        boolean nullable = !expr.name.source.equals("this")
                && (symbol instanceof MemberSymbol member
                        ? table.isNullable(member) && table.isNullable(type)
                        : symbol.isParameter() && table.isNullable(type));
        return SymbolResult.of(symbol, type, substitutions, nullable);
    }

    @Override
    public SymbolResult visitParenthesizedExpr(ParenthesizedExpr expr) {
        if (expr == null || expr.inner == null)
            return null;
        SymbolResult innerResult = expr(expr.inner);
        if (innerResult == null)
            return null;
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

        List<Symbol> substitutions = memberTypeSubstitutions(objectType, member);
        Symbol memberType = isCallable(member)
                ? null
                : substituteType(table.unwrap(member), substitutions);
        expr.symbol = member;
        return SymbolResult.of(
                member, memberType, substitutions,
                table.isNullable(member)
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
                table.isNullable(selected != null ? selected : callable)
                        && table.isNullable(resolution.getType()));
    }

    private Symbol expressionSymbol(SymbolResult result) {
        if (result == null)
            return null;
        return result.getType() != null ? result.getType() : result.getRaw();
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
            List<Symbol> inheritedSubstitutions) {
        if (candidates == null || candidates.isEmpty())
            return null;

        CallableSymbol candidate = candidates.get(0);
        for (int i = 1; i < candidates.size(); i++) {
            CallableSymbol other = candidates.get(i);
            ClassSymbol candidateOwner = candidate.getDeclaringClass();
            ClassSymbol otherOwner = other.getDeclaringClass();
            if (candidateOwner != null && otherOwner != null
                    && table.isSubtype(otherOwner, candidateOwner)) {
                candidate = other;
                continue;
            }
            if (candidateOwner != null && otherOwner != null
                    && table.isSubtype(candidateOwner, otherOwner))
                continue;

            reportAmbiguousMember(
                    candidate.getName(), callableDescription(candidate),
                    callableDescription(other), callSite);
            break;
        }

        List<Symbol> substitutions = callSubstitutions(
                candidate, explicitTypeArguments, argumentTypes, callSite,
                inheritedSubstitutions, false);
        if (substitutions == null)
            return null;

        List<Symbol> parameterTypes = instantiatedParameterTypes(candidate, substitutions);
        if (!matchesArguments(argumentTypes, parameterTypes, true))
            return null;

        Symbol returnType = substituteType(candidate.getType(), substitutions);
        if (candidate.isClass() && returnType == null)
            returnType = new ParameterizedSymbol(candidate.asClass(),
                    classTypeArguments(candidate.asClass(), substitutions));
        return SymbolResult.of(
                candidate, returnType, substitutions,
                table.isNullable(candidate) && table.isNullable(returnType));
    }

    private SymbolResult unresolvedCallableCall(
            CallableSymbol callable,
            List<Typed> explicitTypeArguments,
            List<Symbol> argumentTypes,
            Positioned callSite,
            List<Symbol> inheritedSubstitutions) {
        List<Symbol> substitutions = callSubstitutions(
                callable, explicitTypeArguments, argumentTypes, callSite,
                inheritedSubstitutions, true);
        if (substitutions == null)
            substitutions = table.copySubstitutions(inheritedSubstitutions);
        Symbol returnType = substituteType(callable.getType(), substitutions);
        if (callable.isClass() && returnType == null)
            returnType = new ParameterizedSymbol(callable.asClass(),
                    classTypeArguments(callable.asClass(), substitutions));
        return SymbolResult.of(
                callable, returnType, substitutions,
                table.isNullable(callable) && table.isNullable(returnType));
    }

    private List<Symbol> callSubstitutions(
            CallableSymbol callable,
            List<Typed> explicitTypeArguments,
            List<Symbol> argumentTypes,
            Positioned callSite,
            List<Symbol> inheritedSubstitutions,
            boolean reportErrors) {
        List<Symbol> substitutions = table.copySubstitutions(inheritedSubstitutions);
        List<TypeParameterSymbol> typeParameters = callable.getTypeParameters();
        for (TypeParameterSymbol parameter : typeParameters)
            table.removeSubstitution(substitutions, parameter.getName());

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

            for (int i = 0; i < Math.min(explicitTypeArguments.size(), typeParameters.size()); i++) {
                Typed typeArgument = explicitTypeArguments.get(i);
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
                table.putSubstitution(substitutions, typeParameters.get(i), type);
            }
        } else if (!typeParameters.isEmpty()) {
            Set<String> genericNames = new java.util.LinkedHashSet<>();
            for (TypeParameterSymbol parameter : typeParameters)
                genericNames.add(parameter.getName());

            List<ParameterSymbol> parameters = callable.getParameters();
            boolean inferenceValid = true;
            for (int i = 0; i < Math.min(parameters.size(), argumentTypes.size()); i++) {
                inferenceValid &= inferTypeArguments(
                        parameters.get(i).getType(), argumentTypes.get(i),
                        genericNames, substitutions);
            }
            if (!inferenceValid)
                return null;

            for (TypeParameterSymbol parameter : typeParameters) {
                if (table.getSubstitution(substitutions, parameter.getName()) == null) {
                    if (reportErrors) {
                        error(callable.node, CANNOT_INFER_TYPE_ARGUMENT.format(
                                parameter.getName(), callable.getName()));
                    }
                    return null;
                }
            }
        }

        if (!satisfiesBounds(callable, substitutions, reportErrors,
                explicitTypeArguments, callSite) && !reportErrors)
            return null;
        return substitutions;
    }

    private boolean inferTypeArguments(
            Symbol parameterType,
            Symbol argumentType,
            Set<String> genericNames,
            List<Symbol> substitutions) {
        if (parameterType == null || argumentType == null)
            return false;

        if (parameterType.isTypeParameter()
                && genericNames.contains(parameterType.getName())) {
            Symbol previous = table.getSubstitution(substitutions, parameterType.getName());
            if (previous == null) {
                table.putSubstitution(substitutions, parameterType, argumentType);
                return true;
            }
            if (table.isVoid(argumentType))
                return true;
            if (table.isVoid(previous)) {
                table.removeSubstitution(substitutions, parameterType.getName());
                table.putSubstitution(substitutions, parameterType, argumentType);
                return true;
            }
            return table.isSametype(previous, argumentType);
        }

        if (parameterType.isParameterized() && argumentType.isParameterized()) {
            ParameterizedSymbol expected = parameterType.asParameterized();
            ParameterizedSymbol actual = argumentType.asParameterized();
            if (expected.getBase() != actual.getBase())
                return true;
            List<Symbol> expectedArguments = expected.getTypeArguments();
            List<Symbol> actualArguments = actual.getTypeArguments();
            if (expectedArguments.size() != actualArguments.size())
                return false;
            for (int i = 0; i < expectedArguments.size(); i++) {
                if (!inferTypeArguments(expectedArguments.get(i), actualArguments.get(i),
                        genericNames, substitutions))
                    return false;
            }
        }
        return true;
    }

    private boolean satisfiesBounds(
            CallableSymbol callable,
            List<Symbol> substitutions,
            boolean reportErrors,
            List<Typed> explicitTypeArguments,
            Positioned callSite) {
        int index = 0;
        for (TypeParameterSymbol parameter : callable.getTypeParameters()) {
            Symbol argument = table.getSubstitution(substitutions, parameter.getName());
            for (Symbol bound : parameter.getBounds()) {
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
            CallableSymbol callable, List<Symbol> substitutions) {
        List<Symbol> types = new ArrayList<>();
        for (ParameterSymbol parameter : callable.getParameters())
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

    private List<Symbol> classTypeArguments(
            ClassSymbol symbol, List<Symbol> substitutions) {
        List<Symbol> arguments = new ArrayList<>();
        for (TypeParameterSymbol parameter : symbol.getTypeParameters()) {
            String name = parameter.getName();
            Symbol argument = table.getSubstitution(substitutions, name);
            arguments.add(argument != null ? argument : parameter);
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

    private List<Symbol> memberTypeSubstitutions(
            Symbol receiverType, MemberSymbol member) {
        List<Symbol> substitutions = new ArrayList<>();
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
            List<Symbol> substitutions,
            Set<ClassSymbol> visited) {
        if (receiverType == null)
            return false;
        if (receiverType.isTypeParameter()) {
            for (Symbol bound : receiverType.asTypeParameter().getBounds()) {
                if (collectMemberTypeSubstitutions(bound, declaringClass, substitutions, visited))
                    return true;
            }
            return false;
        }

        ClassSymbol base = table.getBaseClass(receiverType);
        if (base == null || !visited.add(base))
            return false;

        List<Symbol> currentSubstitutions = new ArrayList<>();
        if (receiverType.isParameterized()) {
            table.putTypeArguments(
                    currentSubstitutions, base.getTypeParameters(),
                    receiverType.asParameterized().getTypeArguments());
        } else if (base == currentClass) {
            table.putTypeParameters(currentSubstitutions, base.getTypeParameters());
        }

        if (base == declaringClass) {
            table.putSubstitutions(substitutions, currentSubstitutions);
            visited.remove(base);
            return true;
        }

        for (SuperSymbol parent : base.getSupers()) {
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
            List<Symbol> substitutions,
            Positioned callSite) {
        if (args == null)
            args = List.of();

        List<ParameterSymbol> parameters =
                callable.getParameters();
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
                        typeName(argType), parameter.getName(), typeName(parameterType)));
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
        List<Symbol> memberSubstitutions =
                table.copySubstitutions(leftResult.getSubstitutions());
        if (leftType.isParameterized())
            table.putTypeArguments(
                    memberSubstitutions, leftType.asParameterized().getBase().getTypeParameters(),
                    leftType.asParameterized().getTypeArguments());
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
                globalCandidates, expr.typeArguments, globalArguments, expr, List.of());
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
                        expr, List.of());
        }
        return null;
    }

    private String typeName(Symbol symbol) {
        if (symbol == null)
            return "<unknown>";
        return symbol.getName();
    }
    private void checkFieldShadowing(ClassSymbol symbol) {
        List<ClassSymbol> hierarchy = classHierarchy(symbol);
        if (hierarchy.size() < 2)
            return;
        for (FieldSymbol field : symbol.getDeclaredFields()) {
            for (ClassSymbol ancestor : hierarchy.subList(1, hierarchy.size())) {
                boolean inherited = ancestor.getDeclaredFields().stream()
                        .anyMatch(candidate -> candidate.getName().equals(field.getName()));
                if (inherited) {
                    error(field.node, FIELD_SHADOWING.format(
                            field.getName(), symbol.getName(), ancestor.getName()));
                    break;
                }
            }
        }
    }
}