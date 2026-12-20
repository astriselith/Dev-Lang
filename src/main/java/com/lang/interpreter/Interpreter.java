package com.lang.interpreter;

import java.util.*;
import java.util.function.Function;
import com.lang.ast.*;
import com.lang.symbol.FieldSymbol;
import com.lang.unit.CompilationUnit;
import com.lang.interpreter.value.*;
import com.lang.interpreter.value.ClassValue;
import com.lang.interpreter.value.ClassValue;

/** Executes an AST after the normal Register/Linker/Analyzer pipeline. */
public final class Interpreter implements ExprVisitor<Object>, StmtVisitor<Void> {
    private final List<CompilationUnit> units;
    private final Environment globals = new Environment(null);
    private final Map<String, ClassValue> classes = new LinkedHashMap<>();
    private final Map<String, MethodValue> functions = new LinkedHashMap<>();
    private final Map<String, Function<List<Object>, Object>> natives = new LinkedHashMap<>();
    private final OperatorRegistry operators = new OperatorRegistry();
    private Environment environment = globals;

    public Interpreter(CompilationUnit unit) { this(List.of(unit)); }
    public Interpreter(List<CompilationUnit> units) {
        this.units = List.copyOf(units);
        registerNative("print", args -> {
            System.out.println(args.isEmpty() ? "null" : stringify(args.get(0))); return null;
        });
        registerNative("println", args -> {
            System.out.println(args.isEmpty() ? "" : stringify(args.get(0))); return null;
        });
        operators.addDefault(OperatorRegistry.Type.named("OutputStream"), Operator.INFIX, "<<",
                (vm, expr, args) -> {
                    OutputStreamValue stream = (com.lang.interpreter.value.OutputStreamValue) args.get(0).get();
                    stream.write(vm.stringifyValue(args.get(1).get()));
                    return stream;
                });
        operators.addDefault(OperatorRegistry.Type.named("OutputStream"), Operator.POSTFIX, ">",
                (vm, expr, args) -> {
                    OutputStreamValue stream = (com.lang.interpreter.value.OutputStreamValue) args.get(0).get();
                    stream.flush();
                    return null;
                });
    }

    public void registerNative(String name, Function<List<Object>, Object> function) {
        natives.put(name, function);
    }

    public OperatorRegistry getOperators() {
        return operators;
    }

    /** Executes global initializers and invokes main() when it exists. */
    public Object execute() { return execute("main", false); }
    public Object execute(String entryPoint) { return execute(entryPoint, true); }

    private Object execute(String entryPoint, boolean required) {
        for (CompilationUnit unit : units) {
            for (ClassDecl declaration : unit.getClasses()) {
                ClassValue classValue = new ClassValue(declaration);
                classes.put(declaration.name.source, classValue);
                for (MemberDecl member : declaration.members) {
                    if (member instanceof FieldDecl field) classValue.addField(new FieldValue(field));
                    else if (member instanceof MethodDecl method)
                        classValue.addMethod(createMethodValue(method, globals));
                    else if (member instanceof OperatorDecl operator) {
                        OperatorValue operatorValue = new OperatorValue(operator, operands -> {
                            InstanceValue receiver = operands.isEmpty() || !(operands.get(0) instanceof InstanceValue)
                                    ? null : (InstanceValue) operands.get(0);
                            List<Value> values = receiver == null ? operands : operands.subList(1, operands.size());
                            return asValue(invokeCallable(operator, globals, receiver, values));
                        });
                        classValue.addOperator(operatorValue);
                    }
                }
            }
            for (MethodDecl declaration : unit.getMethods())
                functions.put(declaration.name.source, createMethodValue(declaration, globals));
        }
        registerDeclaredOperators();
        for (CompilationUnit unit : units)
            for (FieldDecl field : unit.getFields())
                globals.define(field.name.source, field.value == null ? NullValue.INSTANCE : evaluate(field.value));
        globals.define("output", new com.lang.interpreter.value.OutputStreamValue());

        MethodValue entry = functions.get(entryPoint);
        if (entry == null) {
            if (required) throw new RuntimeException("Entry point not found: " + entryPoint);
            return null;
        }
        return call(entry, List.of());
    }

    private Object evaluate(Expr expr) { return expr == null ? null : expr.accept(this); }
    private void execute(Stmt stmt) { if (stmt != null) stmt.accept(this); }

    private MethodValue createMethodValue(MethodDecl declaration, Environment closure) {
        return new MethodValue(declaration, (receiver, arguments) -> {
            InstanceValue instance = receiver instanceof InstanceValue value ? value : null;
            return asValue(invokeCallable(declaration, closure, instance, arguments));
        });
    }

    private Object call(MethodValue function, List<Object> args) {
        List<Value> values = new ArrayList<>(args.size());
        for (Object arg : args) values.add(asValue(arg));
        return function.invoke(null, values);
    }

    private Object invokeCallable(CallableDecl declaration, Environment closure,
            InstanceValue receiver, List<Value> args) {
        Environment previous = environment;
        environment = new Environment(closure);
        try {
            if (receiver != null) environment.define("this", receiver);
            List<ParameterDecl> params = declaration.parameters == null ? List.of() : declaration.parameters;
            if (args.size() != params.size())
                throw new RuntimeException("Expected " + params.size() + " argument(s), got " + args.size());
            for (int i = 0; i < params.size(); i++) environment.define(params.get(i).name.source, args.get(i));
            BlockStmt body = declaration instanceof MethodDecl method ? method.body
                    : declaration instanceof OperatorDecl operator ? operator.body : null;
            execute(body);
            return NullValue.INSTANCE;
        } catch (ReturnSignal signal) {
            return asValue(signal.value);
        } finally { environment = previous; }
    }

    private Object construct(ClassValue type, List<Object> args) {
        ClassDecl declaration = type.getDeclaration();
        List<ParameterDecl> params = declaration.parameters == null ? List.of() : declaration.parameters;
        if (args.size() != params.size())
            throw new RuntimeException("Constructor " + declaration.name.source + " expects "
                    + params.size() + " argument(s), got " + args.size());
        InstanceValue instance = new InstanceValue(type);
        Environment previous = environment;
        environment = new Environment(globals);
        try {
            environment.define("this", instance);
            for (int i = 0; i < params.size(); i++) environment.define(params.get(i).name.source, args.get(i));
            for (MemberDecl member : declaration.members) {
                if (member instanceof FieldDecl field)
                    instance.addField(new FieldValue(field, asValue(evaluate(field.value))));
            }
        } finally { environment = previous; }
        return instance;
    }

    @Override public Object visitLiteralExpr(LiteralExpr expr) {
        if (expr.isNull()) return NullValue.INSTANCE;
        if (expr.isBoolean()) return new BoolValue(Boolean.parseBoolean(expr.value));
        if (expr.isInt()) return new IntValue(Long.decode(expr.value.replace("_", "")));
        if (expr.isFloat()) return new FloatValue(Double.parseDouble(expr.value.replace("_", "")));
        if (expr.isString()) return new StringValue(decodeString(expr.value));
        return NullValue.INSTANCE;
    }

    @Override public Object visitRefExpr(RefExpr expr) {
        String name = expr.name.source;
        if (environment.contains(name)) return environment.get(name);
        if (functions.containsKey(name)) return functions.get(name);
        if (classes.containsKey(name)) return classes.get(name);
        if (natives.containsKey(name)) return natives.get(name);
        throw new RuntimeException("Undefined runtime name: " + name);
    }

    @Override public Object visitMemberExpr(MemberExpr expr) {
        Object object = evaluate(expr.object);
        String name = expr.name.source;
        if (unbox(object) == null) throw new RuntimeException("Cannot access '" + name + "' on null");
        if (object instanceof InstanceValue instance) {
            FieldValue field = instance.getField(name);
            if (field != null) return field.getValue();
            MethodValue method = instance.getClassValue().getMethod(name);
            if (method != null) return method.bind(instance);
        }
        if (object instanceof Map<?, ?> map) return map.get(name);
        throw new RuntimeException("Unknown member: " + name);
    }

    @Override public Object visitCallExpr(CallExpr expr) {
        Object callee = evaluate(expr.callee);
        List<Object> args = new ArrayList<>();
        if (expr.arguments != null) for (Expr arg : expr.arguments) args.add(evaluate(arg));
        if (callee instanceof MethodValue method) return call(method, args);
        if (callee instanceof ClassValue type) return construct(type, args);
        if (callee instanceof Function<?, ?>) {
            @SuppressWarnings("unchecked") Function<List<Object>, Object> nativeFn =
                    (Function<List<Object>, Object>) callee;
            List<Object> nativeArgs = new ArrayList<>(args.size());
            for (Object arg : args) nativeArgs.add(unbox(arg));
            return box(nativeFn.apply(nativeArgs));
        }
        throw new RuntimeException("Expression is not callable");
    }

    @Override public Object visitParenthesizedExpr(ParenthesizedExpr expr) { return evaluate(expr.inner); }

    @Override public Object visitOperatorExpr(OperatorExpr expr) {
        if (expr.operands == null || expr.operands.isEmpty())
            throw new RuntimeException("Operator expression has no operands");
        List<java.util.function.Supplier<Object>> operands = new ArrayList<>();
        Expr firstOperand = expr.operands.get(0);
        Object first = null;
        OperatorRegistry.Handler handler = null;
        if (firstOperand instanceof RefExpr || (firstOperand instanceof MemberExpr member && member.symbol instanceof FieldSymbol)) {
            com.lang.interpreter.value.ReferenceValue reference = reference(firstOperand);
            handler = operators.find(runtimeType(reference), expr.kind,
                    expr.operator != null ? expr.operator.lexeme : null);
            if (handler != null) first = reference;
        }
        if (handler == null) first = unbox(evaluate(firstOperand));
        Object firstValue = first;
        operands.add(() -> firstValue);
        for (int i = 1; i < expr.operands.size(); i++) {
            Expr operand = expr.operands.get(i);
            operands.add(() -> unbox(evaluate(operand)));
        }
        OperatorRegistry.Type type = runtimeType(first);
        if (handler == null) handler = operators.find(type, expr.kind,
                expr.operator != null ? expr.operator.lexeme : null);
        if (handler == null)
            throw new RuntimeException("No runtime implementation for operator "
                    + (expr.operator != null ? expr.operator.lexeme : "?")
                    + " on " + type.name());
        return box(handler.apply(this, expr, operands));
    }

    private OperatorRegistry.Type runtimeType(Object value) {
        if (value instanceof com.lang.interpreter.value.ReferenceValue) return OperatorRegistry.Type.named("ReferenceValue");
        if (value instanceof com.lang.interpreter.value.OutputStreamValue) return OperatorRegistry.Type.named("OutputStream");
        if (value instanceof InstanceValue instance)
            return OperatorRegistry.Type.named(instance.getClassValue().getName());
        value = unbox(value);
        if (value == null) return OperatorRegistry.Type.any();
        return OperatorRegistry.Type.of(value.getClass());
    }

    private OperatorRegistry.Type declaredType(Typed typed) {
        if (typed == null) return OperatorRegistry.Type.any();
        String name = typed.getName();
        return switch (name) {
            case "Int" -> OperatorRegistry.Type.of(Long.class);
            case "Float" -> OperatorRegistry.Type.of(Double.class);
            case "Bool" -> OperatorRegistry.Type.of(Boolean.class);
            case "String", "Stringfiable" -> OperatorRegistry.Type.of(String.class);
            default -> OperatorRegistry.Type.named(name);
        };
    }

    private void registerDeclaredOperators() {
        // Register globals first; class-specific operators override them.
        for (CompilationUnit unit : units) {
            for (OperatorDecl declaration : unit.getOperators()) {
                if (declaration.body == null) continue;
                OperatorRegistry.Type key = declaration.parameters == null
                        || declaration.parameters.isEmpty()
                        ? OperatorRegistry.Type.any()
                        : declaredType(declaration.parameters.get(0).type);
                operators.add(key, declaration.kind, declaration.operator.lexeme,
                        (vm, expr, args) -> {
                            List<Object> values = new ArrayList<>();
                            for (java.util.function.Supplier<Object> arg : args)
                                values.add(arg.get());
                            return vm.callOperator(declaration, null, values);
                        });
            }
        }
        for (CompilationUnit unit : units) {
            for (ClassDecl type : unit.getClasses()) {
                for (MemberDecl member : type.members) {
                    if (!(member instanceof OperatorDecl declaration) || declaration.body == null)
                        continue;
                    OperatorRegistry.Type key = OperatorRegistry.Type.named(type.name.source);
                    operators.add(key, declaration.kind, declaration.operator.lexeme,
                            (vm, expr, args) -> {
                                InstanceValue receiver = (InstanceValue) args.get(0).get();
                                List<Object> values = new ArrayList<>();
                                if (declaration.isInfix()) values.add(args.get(1).get());
                                return vm.callOperator(declaration, receiver, values);
                            });
                }
            }
        }
    }

    Object callOperator(OperatorDecl declaration, InstanceValue receiver, List<Object> args) {
        List<Value> values = new ArrayList<>(args.size());
        for (Object arg : args) values.add(asValue(arg));
        return invokeCallable(declaration, globals, receiver, values);
    }

    private com.lang.interpreter.value.ReferenceValue reference(Expr target) {
        if (target instanceof RefExpr || target instanceof MemberExpr) {
            return new com.lang.interpreter.value.ReferenceValue(() -> evaluate(target), value -> assign(target, value));
        }
        throw new RuntimeException("Invalid assignment target");
    }

    private void assign(Expr target, Object value) {
        if (target instanceof RefExpr ref) {
            environment.assign(ref.name.source, value);
            return;
        }
        if (target instanceof MemberExpr member) {
            Object owner = evaluate(member.object);
            if (owner instanceof InstanceValue instance) {
                FieldValue field = instance.getField(member.name.source);
                if (field == null) {
                    FieldDecl declaration = findField(instance.getClassValue().getDeclaration(), member.name.source);
                    if (declaration == null) throw new RuntimeException("Unknown field: " + member.name.source);
                    field = new FieldValue(declaration);
                    instance.addField(field);
                }
                field.setValue(asValue(value));
                return;
            }
        }
        throw new RuntimeException("Invalid assignment target");
    }

    private boolean truthy(Object value) {
        value = unbox(value);
        if (value == null) return false;
        if (value instanceof Boolean b) return b;
        if (value instanceof Number n) return n.doubleValue() != 0;
        if (value instanceof String s) return !s.isEmpty();
        return true;
    }

    private FieldDecl findField(ClassDecl declaration, String name) {
        for (MemberDecl member : declaration.members)
            if (member instanceof FieldDecl field && field.name.source.equals(name)) return field;
        return null;
    }

    @Override public Void visitLetStmt(LetStmt stmt) {
        environment.define(stmt.name.source, evaluate(stmt.value)); return null;
    }
    @Override public Void visitIfStmt(IfStmt stmt) {
        execute(truthy(evaluate(stmt.condition)) ? stmt.thenBranch : stmt.elseBranch); return null;
    }
    @Override public Void visitWhileStmt(WhileStmt stmt) {
        while (truthy(evaluate(stmt.condition))) {
            try { execute(stmt.body); }
            catch (ContinueSignal ignored) { }
            catch (BreakSignal ignored) { break; }
        }
        return null;
    }
    @Override public Void visitBlockStmt(BlockStmt stmt) {
        Environment previous = environment; environment = new Environment(previous);
        try { if (stmt.statements != null) for (Stmt s : stmt.statements) execute(s); }
        finally { environment = previous; }
        return null;
    }
    @Override public Void visitReturnStmt(ReturnStmt stmt) {
        throw new ReturnSignal(evaluate(stmt.value));
    }
    @Override public Void visitBreakStmt(BreakStmt stmt) { throw new BreakSignal(); }
    @Override public Void visitContinueStmt(ContinueStmt stmt) { throw new ContinueSignal(); }
    @Override public Void visitExprStmt(ExprStmt stmt) { evaluate(stmt.expression); return null; }

    private String stringifyValue(Object value) {
        if (value == null) return "null";
        if (value instanceof InstanceValue instance) {
            MethodValue method = instance.getClassValue().getMethod("stringfy");
            if (method != null) {
                Object result = call(method.bind(instance), List.of());
                return result == null ? "null" : String.valueOf(result);
            }
            return instance.getClassValue().getName() + " instance";
        }
        return String.valueOf(unbox(value));
    }

    private static String stringify(Object value) {
        value = unbox(value);
        if (value == null) return "null";
        if (value instanceof InstanceValue i) return i.getClassValue().getName() + " instance";
        return String.valueOf(value);
    }

    private static Value asValue(Object value) {
        if (value instanceof Value runtimeValue) return runtimeValue;
        if (value == null) return NullValue.INSTANCE;
        if (value instanceof Boolean b) return new BoolValue(b);
        if (value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long)
            return new IntValue(((Number) value).longValue());
        if (value instanceof Number n) return new FloatValue(n.doubleValue());
        if (value instanceof String text) return new StringValue(text);
        throw new IllegalArgumentException("Unsupported runtime value: " + value.getClass().getName());
    }

    private static Object unbox(Object value) {
        if (value instanceof com.lang.interpreter.value.ReferenceValue || value instanceof InstanceValue
                || value instanceof ClassValue || value instanceof MethodValue
                || value instanceof com.lang.interpreter.value.OutputStreamValue) return value;
        return value instanceof Value runtimeValue ? runtimeValue.unwrap() : value;
    }

    private static Object box(Object value) {
        return asValue(value);
    }

    private String decodeString(String value) {
        if (value == null || value.length() < 2) return value;
        return value.substring(1, value.length() - 1).replace("\\n", "\n")
                .replace("\\r", "\r").replace("\\t", "\t")
                .replace("\\\"", "\"").replace("\\\\", "\\");
    }

    private static final class Environment {
        final Environment parent; final Map<String, Value> values = new LinkedHashMap<>();
        Environment(Environment parent) { this.parent = parent; }
        void define(String name, Object value) { values.put(name, asValue(value)); }
        boolean contains(String name) { return values.containsKey(name) || parent != null && parent.contains(name); }
        Value get(String name) {
            if (values.containsKey(name)) return values.get(name);
            if (parent != null) return parent.get(name);
            throw new RuntimeException("Undefined variable: " + name);
        }
        void assign(String name, Object value) {
            if (values.containsKey(name)) { values.put(name, asValue(value)); return; }
            if (parent != null) { parent.assign(name, value); return; }
            throw new RuntimeException("Undefined variable: " + name);
        }
    }
    private static final class ReturnSignal extends RuntimeException {
        final Object value; ReturnSignal(Object value) { super(null, null, false, false); this.value = value; }
    }
    private static final class BreakSignal extends RuntimeException {
        BreakSignal() { super(null, null, false, false); }
    }
    private static final class ContinueSignal extends RuntimeException {
        ContinueSignal() { super(null, null, false, false); }
    }
}
