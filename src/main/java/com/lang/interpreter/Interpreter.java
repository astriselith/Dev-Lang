package com.lang.interpreter;

import java.util.*;
import java.util.function.Function;
import com.lang.ast.*;
import com.lang.unit.CompilationUnit;

/** Executes an AST after the normal Register/Linker/Analyzer pipeline. */
public final class Interpreter implements ExprVisitor<Object>, StmtVisitor<Void> {
    private final List<CompilationUnit> units;
    private final Environment globals = new Environment(null);
    private final Map<String, RuntimeClass> classes = new LinkedHashMap<>();
    private final Map<String, RuntimeFunction> functions = new LinkedHashMap<>();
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
                    RuntimeOutputStream stream = (RuntimeOutputStream) args.get(0).get();
                    stream.write(vm.stringifyValue(args.get(1).get()));
                    return stream;
                });
        operators.addDefault(OperatorRegistry.Type.named("OutputStream"), Operator.POSTFIX, ">",
                (vm, expr, args) -> {
                    RuntimeOutputStream stream = (RuntimeOutputStream) args.get(0).get();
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
            for (ClassDecl declaration : unit.getClasses())
                classes.put(declaration.name.source, new RuntimeClass(declaration));
            for (MethodDecl declaration : unit.getMethods())
                functions.put(declaration.name.source, new RuntimeFunction(declaration, globals, null));
        }
        registerDeclaredOperators();
        for (CompilationUnit unit : units)
            for (FieldDecl field : unit.getFields())
                globals.define(field.name.source, field.value == null ? null : evaluate(field.value));
        globals.define("output", new RuntimeOutputStream());

        RuntimeFunction entry = functions.get(entryPoint);
        if (entry == null) {
            if (required) throw new RuntimeException("Entry point not found: " + entryPoint);
            return null;
        }
        return call(entry, List.of());
    }

    private Object evaluate(Expr expr) { return expr == null ? null : expr.accept(this); }
    private void execute(Stmt stmt) { if (stmt != null) stmt.accept(this); }

    private Object call(RuntimeFunction function, List<Object> args) {
        CallableDecl declaration = function.declaration;
        Environment previous = environment;
        environment = new Environment(function.closure);
        try {
            if (function.receiver != null) environment.define("this", function.receiver);
            List<ParameterDecl> params = declaration.parameters == null ? List.of() : declaration.parameters;
            if (args.size() != params.size())
                throw new RuntimeException("Expected " + params.size() + " argument(s), got " + args.size());
            for (int i = 0; i < params.size(); i++) environment.define(params.get(i).name.source, args.get(i));
            BlockStmt body = declaration instanceof MethodDecl m ? m.body
                    : declaration instanceof OperatorDecl o ? o.body : null;
            execute(body);
            return null;
        } catch (ReturnSignal signal) {
            return signal.value;
        } finally { environment = previous; }
    }

    private Object construct(RuntimeClass type, List<Object> args) {
        ClassDecl declaration = type.declaration;
        List<ParameterDecl> params = declaration.parameters == null ? List.of() : declaration.parameters;
        if (args.size() != params.size())
            throw new RuntimeException("Constructor " + declaration.name.source + " expects "
                    + params.size() + " argument(s), got " + args.size());
        RuntimeInstance instance = new RuntimeInstance(type);
        Environment previous = environment;
        environment = new Environment(globals);
        try {
            environment.define("this", instance);
            for (int i = 0; i < params.size(); i++) environment.define(params.get(i).name.source, args.get(i));
            for (MemberDecl member : declaration.members)
                if (member instanceof FieldDecl field)
                    instance.fields.put(field.name.source, evaluate(field.value));
        } finally { environment = previous; }
        return instance;
    }

    @Override public Object visitLiteralExpr(LiteralExpr expr) {
        if (expr.isNull()) return null;
        if (expr.isBoolean()) return Boolean.parseBoolean(expr.value);
        if (expr.isInt()) return Long.decode(expr.value.replace("_", ""));
        if (expr.isFloat()) return Double.parseDouble(expr.value.replace("_", ""));
        if (expr.isString()) return decodeString(expr.value);
        return null;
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
        if (object == null) throw new RuntimeException("Cannot access '" + name + "' on null");
        if (object instanceof RuntimeInstance instance) {
            if (instance.fields.containsKey(name)) return instance.fields.get(name);
            MethodDecl method = findMethod(instance.type.declaration, name);
            if (method != null) return new RuntimeFunction(method, globals, instance);
        }
        if (object instanceof Map<?, ?> map) return map.get(name);
        throw new RuntimeException("Unknown member: " + name);
    }

    @Override public Object visitCallExpr(CallExpr expr) {
        Object callee;
        if (expr.callee instanceof MemberExpr member) {
            Object target = evaluate(member.object);
            if (target instanceof RuntimeInstance instance) {
                MethodDecl method = findMethod(instance.type.declaration, member.name.source);
                if (method == null) throw new RuntimeException("Unknown method: " + member.name.source);
                callee = new RuntimeFunction(method, globals, instance);
            } else callee = evaluate(expr.callee);
        } else callee = evaluate(expr.callee);

        List<Object> args = new ArrayList<>();
        if (expr.arguments != null) for (Expr arg : expr.arguments) args.add(evaluate(arg));
        if (callee instanceof RuntimeFunction function) return call(function, args);
        if (callee instanceof RuntimeClass type) return construct(type, args);
        if (callee instanceof Function<?, ?>) {
            @SuppressWarnings("unchecked") Function<List<Object>, Object> nativeFn =
                    (Function<List<Object>, Object>) callee;
            return nativeFn.apply(args);
        }
        throw new RuntimeException("Expression is not callable");
    }

    @Override public Object visitParenthesizedExpr(ParenthesizedExpr expr) { return evaluate(expr.inner); }

    @Override public Object visitOperatorExpr(OperatorExpr expr) {
        if (expr.operands == null || expr.operands.isEmpty())
            throw new RuntimeException("Operator expression has no operands");
        List<java.util.function.Supplier<Object>> operands = new ArrayList<>();
        for (int i = 0; i < expr.operands.size(); i++) {
            Expr operand = expr.operands.get(i);
            if (i == 0 && expr.isInfix() && expr.operator != null
                    && "=".equals(expr.operator.lexeme)) {
                operands.add(() -> reference(operand));
            } else {
                operands.add(() -> evaluate(operand));
            }
        }
        Object first = operands.get(0).get();
        operands.set(0, () -> first);
        OperatorRegistry.Type type = runtimeType(first);
        OperatorRegistry.Handler handler = operators.find(type, expr.kind,
                expr.operator != null ? expr.operator.lexeme : null);
        if (handler == null)
            throw new RuntimeException("No runtime implementation for operator "
                    + (expr.operator != null ? expr.operator.lexeme : "?")
                    + " on " + type.name());
        return handler.apply(this, expr, operands);
    }

    private OperatorRegistry.Type runtimeType(Object value) {
        if (value instanceof RuntimeRef) return OperatorRegistry.Type.named("RuntimeRef");
        if (value instanceof RuntimeOutputStream) return OperatorRegistry.Type.named("OutputStream");
        if (value instanceof RuntimeInstance instance)
            return OperatorRegistry.Type.named(instance.type.declaration.name.source);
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
                                RuntimeInstance receiver = (RuntimeInstance) args.get(0).get();
                                List<Object> values = new ArrayList<>();
                                if (declaration.isInfix()) values.add(args.get(1).get());
                                return vm.callOperator(declaration, receiver, values);
                            });
                }
            }
        }
    }

    Object callOperator(OperatorDecl declaration, RuntimeInstance receiver, List<Object> args) {
        return call(new RuntimeFunction(declaration, globals, receiver), args);
    }

    private RuntimeRef reference(Expr target) {
        if (target instanceof RefExpr || target instanceof MemberExpr) {
            return new RuntimeRef(() -> evaluate(target), value -> assign(target, value));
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
            if (owner instanceof RuntimeInstance instance) {
                instance.fields.put(member.name.source, value);
                return;
            }
        }
        throw new RuntimeException("Invalid assignment target");
    }

    private boolean truthy(Object value) {
        if (value == null) return false;
        if (value instanceof Boolean b) return b;
        if (value instanceof Number n) return n.doubleValue() != 0;
        if (value instanceof String s) return !s.isEmpty();
        return true;
    }

    private MethodDecl findMethod(ClassDecl declaration, String name) {
        for (MemberDecl member : declaration.members)
            if (member instanceof MethodDecl method && method.name.source.equals(name)) return method;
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

    private RuntimeException unsupported(String op) { return new RuntimeException("Unsupported operator: " + op); }
    private String stringifyValue(Object value) {
        if (value == null) return "null";
        if (value instanceof RuntimeInstance instance) {
            MethodDecl method = findMethod(instance.type.declaration, "stringfy");
            if (method != null) {
                Object result = call(new RuntimeFunction(method, globals, instance), List.of());
                return result == null ? "null" : String.valueOf(result);
            }
            return instance.type.declaration.name.source + " instance";
        }
        return String.valueOf(value);
    }

    private static String stringify(Object value) {
        if (value == null) return "null";
        if (value instanceof RuntimeInstance i) return i.type.declaration.name.source + " instance";
        return String.valueOf(value);
    }
    private String decodeString(String value) {
        if (value == null || value.length() < 2) return value;
        return value.substring(1, value.length() - 1).replace("\\n", "\n")
                .replace("\\r", "\r").replace("\\t", "\t")
                .replace("\\\"", "\"").replace("\\\\", "\\");
    }

    private static final class Environment {
        final Environment parent; final Map<String, Object> values = new LinkedHashMap<>();
        Environment(Environment parent) { this.parent = parent; }
        void define(String name, Object value) { values.put(name, value); }
        boolean contains(String name) { return values.containsKey(name) || parent != null && parent.contains(name); }
        Object get(String name) {
            if (values.containsKey(name)) return values.get(name);
            if (parent != null) return parent.get(name);
            throw new RuntimeException("Undefined variable: " + name);
        }
        void assign(String name, Object value) {
            if (values.containsKey(name)) { values.put(name, value); return; }
            if (parent != null) { parent.assign(name, value); return; }
            throw new RuntimeException("Undefined variable: " + name);
        }
    }
    public static final class RuntimeRef {
        private final java.util.function.Supplier<Object> getter;
        private final java.util.function.Consumer<Object> setter;

        RuntimeRef(java.util.function.Supplier<Object> getter,
                java.util.function.Consumer<Object> setter) {
            this.getter = getter;
            this.setter = setter;
        }

        public Object get() { return getter.get(); }
        public void set(Object value) { setter.accept(value); }
    }

    private static final class RuntimeOutputStream {
        void write(String value) { System.out.print(value); }
        void flush() { System.out.flush(); }
    }

    private static final class RuntimeClass {
        final ClassDecl declaration; RuntimeClass(ClassDecl declaration) { this.declaration = declaration; }
    }
    private static final class RuntimeInstance {
        final RuntimeClass type; final Map<String, Object> fields = new LinkedHashMap<>();
        RuntimeInstance(RuntimeClass type) { this.type = type; }
    }
    private static final class RuntimeFunction {
        final CallableDecl declaration; final Environment closure; final RuntimeInstance receiver;
        RuntimeFunction(CallableDecl declaration, Environment closure, RuntimeInstance receiver) {
            this.declaration = declaration; this.closure = closure; this.receiver = receiver;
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
