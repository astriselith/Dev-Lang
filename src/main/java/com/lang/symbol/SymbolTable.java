package com.lang.symbol;

import com.lang.ast.Typed;
import com.lang.ast.RefTyped;
import com.lang.ast.ParameterizedRefTyped;
import com.lang.ast.Operator;
import com.lang.ast.Modifier;

import java.util.*;
import java.util.function.Consumer;

public class SymbolTable {

    private final List<ClassSymbol> classes = new ArrayList<>();
    private final List<FieldSymbol> fields = new ArrayList<>();
    private final List<MethodSymbol> methods = new ArrayList<>();
    private final List<OperatorSymbol> operators = new ArrayList<>();

    private final List<Dependency> dependencies = new ArrayList<>();

    private record Dependency(String name, SymbolTable table) {
    }

    public SymbolTable() {

    }

    public void addField(FieldSymbol field) {
        if (field != null)
            fields.add(field);
    }

    public List<FieldSymbol> findField(String name) {
        List<FieldSymbol> matches = new ArrayList<>();
        for (FieldSymbol field : fields) {
            if (field.getName().equals(name))
                matches.add(field);
        }
        return Collections.unmodifiableList(matches);
    }

    public List<FieldSymbol> findField(Symbol owner, String name) {
        List<FieldSymbol> candidates = new ArrayList<>();
        collectFields(owner, name, candidates, new LinkedHashSet<>(), new LinkedHashSet<>());
        return visibleFields(candidates);
    }

    public List<FieldSymbol> findDeclaredField(Symbol owner, String name) {
        ClassSymbol cls = getBaseClass(owner);
        if (cls == null)
            return List.of();
        return cls.getDeclaredFields().stream()
                .filter(field -> field.getName().equals(name))
                .toList();
    }

    public List<FieldSymbol> getFields() {
        return Collections.unmodifiableList(fields);
    }

    public boolean hasField(String name) {
        return !findField(name).isEmpty();
    }

    public boolean hasFields() {
        return !fields.isEmpty();
    }

    public void addMethod(MethodSymbol method) {
        if (method != null)
            methods.add(method);
    }

    public List<MethodSymbol> getMethods() {
        return Collections.unmodifiableList(methods);
    }

    public List<MethodSymbol> findMethod(String name) {
        for (MethodSymbol method : methods) {
            if (method.getName().equals(name))
                return List.of(method);
        }
        return List.of();
    }

    public boolean hasMethod(String name) {
        return !findMethod(name).isEmpty();
    }

    public boolean hasMethods() {
        return !methods.isEmpty();
    }

    public List<MethodSymbol> findMethod(Symbol owner, String name) {
        List<MethodSymbol> candidates = new ArrayList<>();
        collectMethods(owner, name, candidates, new LinkedHashSet<>(), new LinkedHashSet<>());
        return visibleMethods(candidates);
    }

    public List<MethodSymbol> findDeclaredMethod(Symbol owner, String name) {
        ClassSymbol cls = getBaseClass(owner);
        if (cls == null)
            return List.of();
        return cls.getDeclaredMethods().stream()
                .filter(method -> method.getName().equals(name))
                .findFirst()
                .map(List::of)
                .orElseGet(List::of);
    }

    public void addOperator(OperatorSymbol operator) {
        if (operator != null)
            operators.add(operator);
    }

    public List<OperatorSymbol> getOperators() {
        return Collections.unmodifiableList(operators);
    }

    public boolean hasOperator(int fixity, Operator operator) {
        return !findOperator(fixity, operator).isEmpty();
    }

    public List<OperatorSymbol> findOperator(int fixity, Operator requestedOperator) {
        for (OperatorSymbol candidate : operators) {
            if (matchesOperator(candidate, fixity, requestedOperator))
                return List.of(candidate);
        }
        return List.of();
    }

    public List<OperatorSymbol> findOperator(
            Symbol owner, int fixity, Operator operator) {
        List<OperatorSymbol> candidates = new ArrayList<>();
        collectOperators(owner, fixity, operator, candidates,
                new LinkedHashSet<>(), new LinkedHashSet<>());
        return visibleOperators(candidates);
    }

    public List<OperatorSymbol> findDeclaredOperator(
            Symbol owner, int fixity, Operator operator) {
        ClassSymbol cls = getBaseClass(owner);
        if (cls == null)
            return List.of();
        return cls.getDeclaredOperators().stream()
                .filter(candidate -> matchesOperator(candidate, fixity, operator))
                .findFirst()
                .map(List::of)
                .orElseGet(List::of);
    }

    private void collectMethods(
            Symbol owner,
            String name,
            List<MethodSymbol> result,
            Set<ClassSymbol> seenClasses,
            Set<TypeParameterSymbol> seenTypeParameters) {
        if (owner == null)
            return;
        if (owner.isParameterized()) {
            collectMethods(owner.asParameterized().getBase(), name, result,
                    seenClasses, seenTypeParameters);
        } else if (owner.isTypeParameter()) {
            TypeParameterSymbol parameter = owner.asTypeParameter();
            if (seenTypeParameters.add(parameter)) {
                for (Symbol bound : parameter.getBounds())
                    collectMethods(bound, name, result, seenClasses, seenTypeParameters);
            }
        } else if (owner.isClass()) {
            ClassSymbol cls = owner.asClass();
            if (seenClasses.add(cls)) {
                for (MethodSymbol method : cls.getDeclaredMethods()) {
                    if (method.getName().equals(name))
                        result.add(method);
                }
                for (ClassSymbol parent : cls.getBaseSupers())
                    collectMethods(parent, name, result, seenClasses, seenTypeParameters);
            }
        }
    }

    private void collectFields(
            Symbol owner,
            String name,
            List<FieldSymbol> result,
            Set<ClassSymbol> seenClasses,
            Set<TypeParameterSymbol> seenTypeParameters) {
        if (owner == null)
            return;
        if (owner.isParameterized()) {
            collectFields(owner.asParameterized().getBase(), name, result,
                    seenClasses, seenTypeParameters);
        } else if (owner.isTypeParameter()) {
            TypeParameterSymbol parameter = owner.asTypeParameter();
            if (seenTypeParameters.add(parameter)) {
                for (Symbol bound : parameter.getBounds())
                    collectFields(bound, name, result, seenClasses, seenTypeParameters);
            }
        } else if (owner.isClass()) {
            ClassSymbol cls = owner.asClass();
            if (seenClasses.add(cls)) {
                for (FieldSymbol field : cls.getDeclaredFields()) {
                    if (field.getName().equals(name))
                        result.add(field);
                }
                for (ClassSymbol parent : cls.getBaseSupers())
                    collectFields(parent, name, result, seenClasses, seenTypeParameters);
            }
        }
    }

    private void collectOperators(
            Symbol owner,
            int fixity,
            Operator operator,
            List<OperatorSymbol> result,
            Set<ClassSymbol> seenClasses,
            Set<TypeParameterSymbol> seenTypeParameters) {
        if (owner == null)
            return;
        if (owner.isParameterized()) {
            collectOperators(owner.asParameterized().getBase(), fixity, operator, result,
                    seenClasses, seenTypeParameters);
        } else if (owner.isTypeParameter()) {
            TypeParameterSymbol parameter = owner.asTypeParameter();
            if (seenTypeParameters.add(parameter)) {
                for (Symbol bound : parameter.getBounds())
                    collectOperators(bound, fixity, operator, result, seenClasses, seenTypeParameters);
            }
        } else if (owner.isClass()) {
            ClassSymbol cls = owner.asClass();
            if (seenClasses.add(cls)) {
                for (OperatorSymbol candidate : cls.getDeclaredOperators()) {
                    if (matchesOperator(candidate, fixity, operator))
                        result.add(candidate);
                }
                for (ClassSymbol parent : cls.getBaseSupers())
                    collectOperators(parent, fixity, operator, result, seenClasses, seenTypeParameters);
            }
        }
    }

    private boolean matchesOperator(
            OperatorSymbol candidate, int fixity, Operator operator) {
        if (candidate.getKind() != fixity)
            return false;
        String candidateLexeme = candidate.getOperator() != null
                ? candidate.getOperator().lexeme
                : null;
        String requestedLexeme = operator != null ? operator.lexeme : null;
        return Objects.equals(candidateLexeme, requestedLexeme);
    }

    private List<FieldSymbol> visibleFields(List<FieldSymbol> candidates) {
        List<FieldSymbol> visible = new ArrayList<>();
        for (FieldSymbol candidate : candidates) {
            boolean hidden = candidates.stream().anyMatch(other ->
                    other != candidate
                            && other.getName().equals(candidate.getName())
                            && hides(other, candidate));
            if (!hidden)
                visible.add(candidate);
        }
        return Collections.unmodifiableList(visible);
    }

    private List<MethodSymbol> visibleMethods(List<MethodSymbol> candidates) {
        List<MethodSymbol> visible = new ArrayList<>();
        for (MethodSymbol candidate : candidates) {
            boolean hidden = candidates.stream().anyMatch(other ->
                    other != candidate
                            && other.getName().equals(candidate.getName())
                            && hides(other, candidate));
            if (!hidden)
                visible.add(candidate);
        }
        return Collections.unmodifiableList(visible);
    }

    private List<OperatorSymbol> visibleOperators(List<OperatorSymbol> candidates) {
        List<OperatorSymbol> visible = new ArrayList<>();
        for (OperatorSymbol candidate : candidates) {
            boolean hidden = candidates.stream().anyMatch(other ->
                    other != candidate
                            && other.getKind() == candidate.getKind()
                            && Objects.equals(operatorLexeme(other), operatorLexeme(candidate))
                            && hides(other, candidate));
            if (!hidden)
                visible.add(candidate);
        }
        return Collections.unmodifiableList(visible);
    }

    private boolean hides(MemberSymbol visible, MemberSymbol inherited) {
        ClassSymbol visibleOwner = visible.getDeclaringClass();
        ClassSymbol inheritedOwner = inherited.getDeclaringClass();
        return visibleOwner != null && inheritedOwner != null
                && visibleOwner != inheritedOwner
                && isSubtype(visibleOwner, inheritedOwner);
    }

    private String operatorLexeme(OperatorSymbol operator) {
        return operator.getOperator() != null ? operator.getOperator().lexeme : null;
    }

    public void addDependency(String name, SymbolTable table) {
        if (name == null || table == null || table == this)
            return;
        dependencies.removeIf(dependency -> dependency.name().equals(name));
        dependencies.add(new Dependency(name, table));
    }

    public boolean removeDependency(String name) {
        return dependencies.removeIf(dependency -> dependency.name().equals(name));
    }

    public List<SymbolTable> getDependencies() {
        return dependencies.stream().map(Dependency::table).toList();
    }

    public boolean addClass(ClassSymbol symbol) {
        if (symbol == null || findDeclaredClass(symbol.getName()) != null)
            return false;
        classes.add(symbol);
        return true;
    }

    public ClassSymbol getClass(String name) {
        ClassSymbol local = findDeclaredClass(name);
        if (local != null)
            return local;

        for (Dependency dependency : dependencies) {
            ClassSymbol found = dependency.table().getClass(name);
            if (found != null)
                return found;
        }
        return null;
    }

    public boolean hasClass(String name) {
        if (findDeclaredClass(name) != null)
            return true;

        for (Dependency dependency : dependencies) {
            if (dependency.table().hasClass(name))
                return true;
        }
        return false;
    }

    public List<ClassSymbol> getClasses() {
        return Collections.unmodifiableList(classes);
    }

    public List<ClassSymbol> getVisibleClasses() {
        List<ClassSymbol> result = new ArrayList<>();
        for (Dependency dependency : dependencies) {
            for (ClassSymbol symbol : dependency.table().getVisibleClasses())
                addOrReplaceClass(result, symbol);
        }
        for (ClassSymbol symbol : classes)
            addOrReplaceClass(result, symbol);
        return Collections.unmodifiableList(result);
    }

    private ClassSymbol findDeclaredClass(String name) {
        return classes.stream().filter(symbol -> symbol.getName().equals(name))
                .findFirst().orElse(null);
    }

    private void addOrReplaceClass(List<ClassSymbol> symbols, ClassSymbol candidate) {
        for (int i = 0; i < symbols.size(); i++) {
            if (symbols.get(i).getName().equals(candidate.getName())) {
                symbols.set(i, candidate);
                return;
            }
        }
        symbols.add(candidate);
    }

    public Symbol unwrap(Symbol sym) {
        if (sym == null)
            return null;
        if (sym.isClass() || sym.isParameterized() || sym.isTypeParameter())
            return sym;
        if (sym.isField())
            return sym.asField().getType();
        if (sym.isMethod())
            return sym.asMethod().getType();
        if (sym.isOperator())
            return sym.asOperator().getType();
        if (sym.isParameter())
            return sym.asParameter().getType();
        return null;
    }

    public Symbol getSubstitution(List<Symbol> substitutions, String name) {
        if (substitutions == null || name == null)
            return null;
        for (int i = substitutions.size() - 2; i >= 0; i -= 2) {
            if (name.equals(substitutions.get(i).getName()))
                return substitutions.get(i + 1);
        }
        return null;
    }

    public boolean hasSubstitution(List<Symbol> substitutions, String name) {
        if (substitutions == null || name == null)
            return false;
        for (int i = substitutions.size() - 2; i >= 0; i -= 2) {
            if (name.equals(substitutions.get(i).getName()))
                return true;
        }
        return false;
    }

    public void putSubstitution(
            List<Symbol> substitutions, Symbol parameter, Symbol value) {
        if (substitutions == null || parameter == null || value == null)
            return;
        substitutions.add(parameter);
        substitutions.add(value);
    }

    public void putSubstitution(
            List<Symbol> substitutions, String name, Symbol value) {
        if (substitutions == null || name == null || value == null)
            return;
        substitutions.add(new TypeParameterSymbol(name));
        substitutions.add(value);
    }

    public void putSubstitutions(List<Symbol> target, List<Symbol> source) {
        if (target == null || source == null)
            return;
        for (int i = 0; i + 1 < source.size(); i += 2)
            putSubstitution(target, source.get(i), source.get(i + 1));
    }

    public void putTypeParameters(
            List<Symbol> substitutions, List<? extends Symbol> parameters) {
        if (substitutions == null || parameters == null)
            return;
        for (Symbol parameter : parameters)
            putSubstitution(substitutions, parameter, parameter);
    }

    public void putTypeArguments(
            List<Symbol> substitutions,
            List<? extends Symbol> parameters,
            List<Symbol> arguments) {
        if (substitutions == null || parameters == null || arguments == null)
            return;
        for (int i = 0; i < Math.min(parameters.size(), arguments.size()); i++)
            putSubstitution(substitutions, parameters.get(i), arguments.get(i));
    }

    public void removeSubstitution(List<Symbol> substitutions, String name) {
        if (substitutions == null || name == null)
            return;
        for (int i = substitutions.size() - 2; i >= 0; i -= 2) {
            if (Objects.equals(name, substitutions.get(i).getName())) {
                substitutions.remove(i + 1);
                substitutions.remove(i);
            }
        }
    }

    public List<Symbol> copySubstitutions(List<Symbol> substitutions) {
        return substitutions == null ? new ArrayList<>() : new ArrayList<>(substitutions);
    }

    public Symbol resolve(Typed type) {
        return resolve(type, List.of(), null);
    }

    public Symbol resolve(
            Typed type, List<Symbol> substitutions, Consumer<Typed> report) {
        if (type == null) {
            return null;
        }

        if (type.isRef()) {
            RefTyped ref = (RefTyped) type;
            String name = ref.name.source;

            Symbol substitution = getSubstitution(substitutions, name);
            if (substitution != null)
                return substitution;

            Symbol symbol = this.getClass(name);

            if (symbol != null) {
                return symbol;
            }

            if (report != null) {
                report.accept(ref);
            }

            return null;
        }

        if (type.isParameterizedRef()) {
            ParameterizedRefTyped param = (ParameterizedRefTyped) type;
            String name = param.name.source;

            Symbol symbol = this.getClass(name);

            if (!(symbol instanceof ClassSymbol baseClass)) {
                if (report != null) {
                    report.accept(param);
                }

                if (param.typeArguments != null) {
                    param.typeArguments.forEach(t -> resolve(t, substitutions, report));
                }

                return null;
            }

            List<TypeParameterSymbol> typeParameters = baseClass.getTypeParameters();

            if (typeParameters.size() != param.typeArguments.size()) {
                if (report != null) {
                    report.accept(param);
                }
                return null;
            }

            List<Symbol> typeArgs = new ArrayList<>();

            int index = 0;
            for (TypeParameterSymbol parameter : typeParameters) {
                Typed arg = param.typeArguments.get(index++);

                Symbol resolvedArg = resolve(arg, substitutions, report);

                if (resolvedArg == null)
                    return null;
                typeArgs.add(resolvedArg);
            }

            return new ParameterizedSymbol(baseClass, typeArgs);
        }

        return null;
    }

    public boolean isSametype(Symbol a, Symbol b) {
        if (a == null || b == null) {
            return a == b;
        }

        if (a == b) {
            return true;
        }

        if (a.isClass() && b.isClass()) {
            return a == b;
        }

        if (a.isParameterized() && b.isParameterized()) {
            ParameterizedSymbol pa = a.asParameterized();
            ParameterizedSymbol pb = b.asParameterized();

            if (pa.getBase() != pb.getBase()) {
                return false;
            }

            List<Symbol> argsA = pa.getTypeArguments();
            List<Symbol> argsB = pb.getTypeArguments();

            if (argsA.size() != argsB.size()) {
                return false;
            }

            for (int i = 0; i < argsA.size(); i++) {
                if (!isSametype(argsA.get(i), argsB.get(i))) {
                    return false;
                }
            }
            return true;
        }

        if (a.isTypeParameter() && b.isTypeParameter()) {
            return a == b;
        }

        if (a.isMethod() && b.isMethod()) {
            MethodSymbol fa = a.asMethod();
            MethodSymbol fb = b.asMethod();

            if (!isSametype(fa.getType(), fb.getType())) {
                return false;
            }

            List<ParameterSymbol> paramsA = fa.getParameters();
            List<ParameterSymbol> paramsB = fb.getParameters();

            if (paramsA.size() != paramsB.size()) {
                return false;
            }

            for (int i = 0; i < paramsA.size(); i++) {
                if (!isSametype(paramsA.get(i).getType(), paramsB.get(i).getType())) {
                    return false;
                }
            }
            return true;
        }

        if (a.isField() && b.isField()) {
            return isSametype(a.asField().getType(), b.asField().getType());
        }

        return false;
    }

    public boolean isAssignable(Symbol from, Symbol to) {
        if (from == null || to == null) {
            return false;
        }

        if (isSametype(from, to)) {
            return true;
        }

        if (isVoid(from)) {
            return isNullable(to);
        }

        if (isAny(from) && isAny(to)) {
            return true;
        }

        if (isNumber(from) && isNumber(to)) {
            return true;
        }

        return isSubtype(from, to);
    }

    public boolean isSubtype(Symbol subType, Symbol superType) {
        return isSubtype(subType, superType, new LinkedHashSet<>());
    }

    private boolean isSubtype(
            Symbol subType, Symbol superType, Set<Symbol> visiting) {
        if (subType == null || superType == null)
            return false;
        if (subType == superType)
            return true;
        if (!visiting.add(subType))
            return false;

        try {
            if (isVoid(subType))
                return isNullable(superType);
            if (isAny(superType))
                return true;

            if (superType.isTypeParameter()) {
                for (Symbol bound : superType.asTypeParameter().getBounds()) {
                    if (isSubtype(subType, bound, visiting))
                        return true;
                }
                return false;
            }

            if (subType.isClass()) {
                for (SuperSymbol parent : subType.asClass().getSupers()) {
                    Symbol parentType = parent.getType();
                    if (parentType != null && isSubtype(parentType, superType, visiting))
                        return true;
                }
                return false;
            }

            if (subType.isParameterized()) {
                ParameterizedSymbol subParam = subType.asParameterized();
                ClassSymbol base = subParam.getBase();

                if (isSubtype(base, superType, visiting))
                    return true;

                if (superType.isParameterized()) {
                    ParameterizedSymbol superParam = superType.asParameterized();
                    if (base == superParam.getBase()) {
                        List<Symbol> subArgs = subParam.getTypeArguments();
                        List<Symbol> superArgs = superParam.getTypeArguments();
                        if (subArgs.size() != superArgs.size())
                            return false;
                        for (int i = 0; i < subArgs.size(); i++) {
                            if (!isAssignable(subArgs.get(i), superArgs.get(i)))
                                return false;
                        }
                        return true;
                    }
                }
                return false;
            }

            if (subType.isTypeParameter()) {
                for (Symbol bound : subType.asTypeParameter().getBounds()) {
                    if (isSubtype(bound, superType, visiting))
                        return true;
                }
            }
            return false;
        } finally {
            visiting.remove(subType);
        }
    }

    public boolean isComparable(Symbol a, Symbol b) {
        if (a == null || b == null) {
            return false;
        }

        if (isSametype(a, b)) {
            return true;
        }

        if (isNumeric(a) && isNumeric(b)) {
            return true;
        }

        if (isString(a) && isString(b)) {
            return true;
        }

        if (isBool(a) && isBool(b)) {
            return true;
        }

        if (isVoid(a) || isVoid(b)) {
            return true;
        }

        if (isAssignable(a, b) || isAssignable(b, a)) {
            return true;
        }

        return hasCommonSupertype(a, b);
    }

    public boolean hasCommonSupertype(Symbol a, Symbol b) {
        if (a == null || b == null) {
            return false;
        }

        if (a == b) {
            return true;
        }

        Set<Symbol> supertypesA = getAllSupertypes(a);

        for (Symbol superA : supertypesA) {
            if (isAssignable(b, superA)) {
                return true;
            }
        }

        Set<Symbol> supertypesB = getAllSupertypes(b);

        for (Symbol superB : supertypesB) {
            if (isAssignable(a, superB)) {
                return true;
            }
        }

        for (Symbol superA : supertypesA) {
            for (Symbol superB : supertypesB) {
                if (isAssignable(superA, superB) || isAssignable(superB, superA)) {
                    return true;
                }
            }
        }

        return false;
    }

    public Set<Symbol> getAllSupertypes(Symbol sym) {
        Set<Symbol> result = new LinkedHashSet<>();
        collectAllSupertypes(sym, result);
        return result;
    }

    private void collectAllSupertypes(Symbol sym, Set<Symbol> result) {
        if (sym == null || !result.add(sym))
            return;

        if (sym.isClass()) {
            for (SuperSymbol parent : sym.asClass().getSupers())
                collectAllSupertypes(parent.getType(), result);
        } else if (sym.isParameterized()) {
            collectAllSupertypes(sym.asParameterized().getBase(), result);
        } else if (sym.isTypeParameter()) {
            for (Symbol bound : sym.asTypeParameter().getBounds())
                collectAllSupertypes(bound, result);
        }
    }

    public Symbol getLeastUpperBound(Symbol a, Symbol b) {
        if (a == null || b == null) {
            return null;
        }

        if (isAssignable(a, b)) {
            return b;
        }

        if (isAssignable(b, a)) {
            return a;
        }

        Set<Symbol> supertypesA = getAllSupertypes(a);
        Set<Symbol> supertypesB = getAllSupertypes(b);

        List<Symbol> common = new ArrayList<>();
        for (Symbol superA : supertypesA) {
            if (supertypesB.contains(superA)) {
                common.add(superA);
            }
        }

        if (common.isEmpty()) {
            return getAny();
        }

        Symbol result = common.get(0);
        for (Symbol candidate : common) {
            if (isAssignable(candidate, result)) {
                result = candidate;
            }
        }

        return result;
    }

    public boolean isNonnull(Symbol sym) {
        return isNonnull(sym, new LinkedHashSet<>());
    }

    private boolean isNonnull(Symbol sym, Set<ClassSymbol> visiting) {
        if (sym == null)
            return false;
        if (sym.isParameterized())
            return isNonnull(sym.asParameterized().getBase(), visiting);
        if (sym.isClass()) {
            ClassSymbol cls = sym.asClass();
            if (cls.hasModifier(Modifier.NONNULL))
                return true;
            if (!visiting.add(cls))
                return false;
            try {
                for (ClassSymbol parent : cls.getBaseSupers()) {
                    if (isNonnull(parent, visiting))
                        return true;
                }
                return false;
            } finally {
                visiting.remove(cls);
            }
        }
        return sym.isMember() && sym.asMember().hasModifier(Modifier.NONNULL);
    }

    public boolean isNullable(Symbol sym) {
        if (sym == null)
            return false;
        if (isVoid(sym))
            return true;
        if (isPrimitive(sym))
            return false;
        if (sym.isParameterized())
            return isNullable(sym.asParameterized().getBase());
        if (sym.isClass() || sym.isMember())
            return !isNonnull(sym);
        return sym.isTypeParameter();
    }

    public boolean isPublic(Symbol sym) {
        return sym != null && sym.isMember()
                && !sym.asMember().hasModifier(Modifier.PRIVATE);
    }

    public boolean isPrivate(Symbol sym) {
        return sym != null && sym.isMember()
                && sym.asMember().hasModifier(Modifier.PRIVATE);
    }

    public ClassSymbol getAny() {
        return getClass("Any");
    }

    public ClassSymbol getNumber() {
        return getClass("Number");
    }

    public ClassSymbol getInt() {
        return getClass("Int");
    }

    public ClassSymbol getFloat() {
        return getClass("Float");
    }

    public ClassSymbol getBool() {
        return getClass("Bool");
    }

    public ClassSymbol getString() {
        return getClass("String");
    }

    public ClassSymbol getVoid() {
        return getClass("Void");
    }

    public ClassSymbol getAnnotation() {
        return getClass("Annotation");
    }

    public boolean isBool(Symbol sym) {
        return sym != null && sym == getBool();
    }

    public boolean isString(Symbol sym) {
        return sym != null && sym == getString();
    }

    public boolean isVoid(Symbol sym) {
        return sym != null && sym == getVoid();
    }

    public boolean isNumber(Symbol sym) {
        if (sym == null)
            return false;
        if (sym == getNumber())
            return true;
        if (isInt(sym))
            return true;
        if (isFloat(sym))
            return true;

        return isSubtype(sym, getNumber());
    }

    public boolean isInt(Symbol sym) {
        return sym != null && sym == getInt();
    }

    public boolean isFloat(Symbol sym) {
        return sym != null && sym == getFloat();
    }

    public boolean isAny(Symbol sym) {
        return sym != null && sym == getAny();
    }

    public boolean isPrimitive(Symbol sym) {
        return isBool(sym) || isInt(sym) || isFloat(sym);
    }

    public boolean isNumeric(Symbol sym) {
        return isInt(sym) || isFloat(sym);
    }

    public boolean isIntegral(Symbol sym) {
        return isInt(sym);
    }

    public boolean isFloating(Symbol sym) {
        return isFloat(sym);
    }

    public boolean isClassType(Symbol sym) {
        return sym != null && (sym.isClass() || sym.isParameterized());
    }

    public ClassSymbol getBaseClass(Symbol sym) {
        if (sym == null) {
            return null;
        }
        if (sym.isClass()) {
            return sym.asClass();
        }
        if (sym.isParameterized()) {
            return sym.asParameterized().getBase();
        }
        return null;
    }

    public boolean isSubtypeOf(Symbol sub, Symbol sup) {
        return isSubtype(sub, sup);
    }

    public boolean isSupertypeOf(Symbol sup, Symbol sub) {
        return isSubtype(sub, sup);
    }
}