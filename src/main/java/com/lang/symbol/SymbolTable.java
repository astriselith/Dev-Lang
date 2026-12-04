package com.lang.symbol;

import com.lang.ast.Typed;
import com.lang.ast.RefTyped;
import com.lang.ast.ParameterizedRefTyped;
import com.lang.ast.Operator;

import java.util.*;
import java.util.function.Consumer;

public class SymbolTable {

    private final Map<String, ClassSymbol> classes = new LinkedHashMap<>();
    private final List<FieldSymbol> fields = new ArrayList<>();
    private final List<MethodSymbol> methods = new ArrayList<>();
    private final List<OperatorSymbol> operators = new ArrayList<>();

    private final Map<String, SymbolTable> dependencies = new LinkedHashMap<>();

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
        return Collections.unmodifiableList(candidates);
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

    public List<MethodSymbol> findMethod(String name, List<Symbol> arguments) {
        List<MethodSymbol> candidates = new ArrayList<>();
        for (MethodSymbol method : methods) {
            if (method.getName().equals(name))
                candidates.add(method);
        }
        return findCallables(candidates, arguments);
    }

    public List<MethodSymbol> getMethods() {
        return Collections.unmodifiableList(methods);
    }

    public List<MethodSymbol> findMethod(String name) {
        List<MethodSymbol> matches = new ArrayList<>();
        for (MethodSymbol method : methods) {
            if (method.getName().equals(name))
                matches.add(method);
        }
        return Collections.unmodifiableList(matches);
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
        return Collections.unmodifiableList(candidates);
    }

    public List<MethodSymbol> findDeclaredMethod(Symbol owner, String name) {
        ClassSymbol cls = getBaseClass(owner);
        if (cls == null)
            return List.of();
        return cls.getDeclaredMethods().stream()
                .filter(method -> method.getName().equals(name))
                .toList();
    }

    public List<MethodSymbol> findDeclaredMethod(
            Symbol owner, String name, List<Symbol> arguments) {
        return findCallables(findDeclaredMethod(owner, name), arguments);
    }

    public List<MethodSymbol> findMethod(Symbol owner, String name, List<Symbol> arguments) {
        return findMethod(findMethod(owner, name), arguments);
    }

    public List<MethodSymbol> findMethod(List<MethodSymbol> candidates, List<Symbol> arguments) {
        return findCallables(candidates, arguments);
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
        List<OperatorSymbol> matches = new ArrayList<>();
        for (OperatorSymbol candidate : operators) {
            if (matchesOperator(candidate, fixity, requestedOperator))
                matches.add(candidate);
        }
        return Collections.unmodifiableList(matches);
    }

    public List<OperatorSymbol> findOperator(
            int fixity, Operator requestedOperator, List<Symbol> arguments) {
        return findCallables(findOperator(fixity, requestedOperator), arguments);
    }

    public List<OperatorSymbol> findOperator(
            Symbol owner, int fixity, Operator operator) {
        List<OperatorSymbol> candidates = new ArrayList<>();
        collectOperators(owner, fixity, operator, candidates,
                new LinkedHashSet<>(), new LinkedHashSet<>());
        return Collections.unmodifiableList(candidates);
    }

    public List<OperatorSymbol> findDeclaredOperator(
            Symbol owner, int fixity, Operator operator) {
        ClassSymbol cls = getBaseClass(owner);
        if (cls == null)
            return List.of();
        return cls.getDeclaredOperators().stream()
                .filter(candidate -> matchesOperator(candidate, fixity, operator))
                .toList();
    }

    public List<OperatorSymbol> findDeclaredOperator(
            Symbol owner, int fixity, Operator operator, List<Symbol> arguments) {
        return findCallables(findDeclaredOperator(owner, fixity, operator), arguments);
    }

    public List<OperatorSymbol> findOperator(
            Symbol owner, int fixity, Operator operator, List<Symbol> arguments) {
        return findOperator(findOperator(owner, fixity, operator), arguments);
    }

    public List<OperatorSymbol> findOperator(
            List<OperatorSymbol> candidates, List<Symbol> arguments) {
        return findCallables(candidates, arguments);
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
                for (Symbol bound : parameter.getBounds().values())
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
                for (Symbol bound : parameter.getBounds().values())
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
                for (Symbol bound : parameter.getBounds().values())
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

    private <T extends CallableSymbol> List<T> findCallables(
            List<T> candidates, List<Symbol> arguments) {
        List<Symbol> actualArguments = arguments != null ? arguments : List.of();
        List<T> exactMatches = new ArrayList<>();
        for (T candidate : candidates) {
            if (matchesSignature(candidate, actualArguments, false))
                exactMatches.add(candidate);
        }
        if (!exactMatches.isEmpty())
            return Collections.unmodifiableList(exactMatches);

        List<T> assignableMatches = new ArrayList<>();
        for (T candidate : candidates) {
            if (matchesSignature(candidate, actualArguments, true))
                assignableMatches.add(candidate);
        }
        return Collections.unmodifiableList(assignableMatches);
    }

    private boolean matchesSignature(
            CallableSymbol callable, List<Symbol> arguments, boolean allowAssignable) {
        List<ParameterSymbol> parameters = new ArrayList<>(callable.getParameters().values());
        if (arguments.size() != parameters.size())
            return false;

        for (int i = 0; i < arguments.size(); i++) {
            Symbol argument = arguments.get(i);
            Symbol parameterType = parameters.get(i).getType();
            if (argument == null || parameterType == null)
                return false;
            boolean matches = allowAssignable
                    ? isAssignable(argument, parameterType)
                    : isSametype(argument, parameterType);
            if (!matches)
                return false;
        }
        return true;
    }

    public void addDependency(String name, SymbolTable table) {
        if (name != null && table != null && table != this)
            dependencies.put(name, table);
    }

    public boolean removeDependency(String name) {
        return dependencies.remove(name) != null;
    }

    public Map<String, SymbolTable> getDependencies() {
        return Collections.unmodifiableMap(dependencies);
    }

    public boolean addClass(ClassSymbol symbol) {
        return classes.putIfAbsent(symbol.getName(), symbol) == null;
    }

    public ClassSymbol getClass(String name) {
        ClassSymbol local = classes.get(name);
        if (local != null)
            return local;

        for (SymbolTable table : dependencies.values()) {
            ClassSymbol found = table.getClass(name);
            if (found != null)
                return found;
        }
        return null;
    }

    public boolean hasClass(String name) {
        if (classes.containsKey(name))
            return true;

        for (SymbolTable table : dependencies.values()) {
            if (table.hasClass(name))
                return true;
        }
        return false;
    }

    public Map<String, ClassSymbol> getClasses() {
        return Collections.unmodifiableMap(classes);
    }

    public Map<String, ClassSymbol> getVisibleClasses() {
        Map<String, ClassSymbol> result = new LinkedHashMap<>();
        for (SymbolTable table : dependencies.values())
            result.putAll(table.getVisibleClasses());

        result.putAll(classes);
        return Collections.unmodifiableMap(result);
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

    public Symbol resolve(Typed type) {
        return resolve(type, new HashMap<>(), null);
    }

    public Symbol resolve(Typed type, Map<String, Symbol> substitutions, Consumer<Typed> report) {
        if (type == null) {
            return null;
        }

        if (type.isRef()) {
            RefTyped ref = (RefTyped) type;
            String name = ref.name.source;

            if (substitutions != null && substitutions.containsKey(name)) {
                return substitutions.get(name);
            }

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

            Map<String, TypeParameterSymbol> typeParameters = baseClass.getTypeParameters();

            if (typeParameters.size() != param.typeArguments.size()) {
                if (report != null) {
                    report.accept(param);
                }
                return null;
            }

            Map<String, Symbol> typeArgs = new LinkedHashMap<>();

            int index = 0;
            for (String paramName : typeParameters.keySet()) {
                Typed arg = param.typeArguments.get(index++);

                Symbol resolvedArg = resolve(arg, substitutions, report);

                if (resolvedArg != null) {
                    typeArgs.put(paramName, resolvedArg);
                }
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

            Map<String, Symbol> argsA = pa.getTypeArguments();
            Map<String, Symbol> argsB = pb.getTypeArguments();

            if (argsA.size() != argsB.size()) {
                return false;
            }

            for (String key : argsA.keySet()) {
                if (!isSametype(argsA.get(key), argsB.get(key))) {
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

            Map<String, ParameterSymbol> paramsA = fa.getParameters();
            Map<String, ParameterSymbol> paramsB = fb.getParameters();

            if (paramsA.size() != paramsB.size()) {
                return false;
            }

            Iterator<String> itA = paramsA.keySet().iterator();
            Iterator<String> itB = paramsB.keySet().iterator();

            while (itA.hasNext() && itB.hasNext()) {
                String nameA = itA.next();
                String nameB = itB.next();

                if (!isSametype(paramsA.get(nameA).getType(), paramsB.get(nameB).getType())) {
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
        if (subType == null || superType == null) {
            return false;
        }

        if (subType == superType) {
            return true;
        }

        if (isVoid(subType)) {
            return isNullable(superType);
        }

        if (isAny(superType)) {
            return true;
        }

        if (superType.isTypeParameter()) {
            TypeParameterSymbol tp = superType.asTypeParameter();
            for (Symbol bound : tp.getBounds().values()) {
                if (isSubtype(subType, bound)) {
                    return true;
                }
            }
            return false;
        }

        if (subType.isClass()) {
            ClassSymbol subClass = subType.asClass();
            for (SuperSymbol parent : subClass.getSupers().values()) {
                Symbol parentType = parent.getType();
                if (parentType == null)
                    continue;

                if (parentType == superType) {
                    return true;
                }
                if (isSubtype(parentType, superType)) {
                    return true;
                }
            }
            return false;
        }

        if (subType.isParameterized()) {
            ParameterizedSymbol subParam = subType.asParameterized();
            ClassSymbol base = subParam.getBase();

            if (isSubtype(base, superType)) {
                return true;
            }

            if (superType.isParameterized()) {
                ParameterizedSymbol superParam = superType.asParameterized();
                if (base == superParam.getBase()) {
                    Map<String, Symbol> subArgs = subParam.getTypeArguments();
                    Map<String, Symbol> superArgs = superParam.getTypeArguments();

                    if (subArgs.size() != superArgs.size()) {
                        return false;
                    }

                    for (String key : subArgs.keySet()) {
                        if (!isAssignable(subArgs.get(key), superArgs.get(key))) {
                            return false;
                        }
                    }
                    return true;
                }
            }

            return false;
        }

        if (subType.isTypeParameter()) {
            TypeParameterSymbol tp = subType.asTypeParameter();
            for (Symbol bound : tp.getBounds().values()) {
                if (isSubtype(bound, superType)) {
                    return true;
                }
            }
            return false;
        }

        return false;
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

        if (sym == null) {
            return result;
        }

        result.add(sym);

        if (sym.isClass()) {
            ClassSymbol cls = sym.asClass();
            for (SuperSymbol parent : cls.getSupers().values()) {
                result.addAll(getAllSupertypes(parent.getType()));
            }
        } else if (sym.isParameterized()) {
            ParameterizedSymbol param = sym.asParameterized();
            result.addAll(getAllSupertypes(param.getBase()));
        } else if (sym.isTypeParameter()) {
            TypeParameterSymbol tp = sym.asTypeParameter();
            for (Symbol bound : tp.getBounds().values()) {
                result.addAll(getAllSupertypes(bound));
            }
        }

        return result;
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

    public boolean isNullable(Symbol sym) {
        if (sym == null) {
            return false;
        }

        if (isVoid(sym)) {
            return true;
        }

        if (isPrimitive(sym))
            return false;

        if (sym.isParameterized())
            return sym.asParameterized().getBase().isNullable();
        if (sym.isClass())
            return sym.asClass().isNullable();
        return sym.isTypeParameter();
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