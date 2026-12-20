package com.lang.interpreter;

import java.util.*;
import java.util.function.Supplier;
import com.lang.ast.Operator;
import com.lang.ast.OperatorExpr;
import com.lang.interpreter.value.ReferenceValue;

/** Runtime dispatch table for operators. */
public final class OperatorRegistry {
    public record Type(String name, Class<?> javaType) {
        public Type {
            Objects.requireNonNull(name, "name");
        }
        public static Type of(Class<?> type) {
            return new Type(type.getName(), type);
        }
        public static Type named(String name) {
            return new Type(name, null);
        }
        public static Type any() { return named("*"); }
    }

    @FunctionalInterface
    public interface Handler {
        Object apply(Interpreter interpreter, OperatorExpr expression,
                List<Supplier<Object>> operands);
    }

    private record Key(Type type, int fixity, String operator) {}
    private final Map<Key, Handler> handlers = new LinkedHashMap<>();

    public OperatorRegistry() {
        registerBuiltins();
    }

    /** Registers or replaces an operator implementation for a runtime type. */
    public void add(Type type, int fixity, String operator, Handler handler) {
        handlers.put(new Key(Objects.requireNonNull(type), fixity,
                Objects.requireNonNull(operator)), Objects.requireNonNull(handler));
    }

    /** Registers a fallback implementation without replacing a more specific one. */
    void addDefault(Type type, int fixity, String operator, Handler handler) {
        handlers.putIfAbsent(new Key(type, fixity, operator), handler);
    }

    public Handler find(Type type, int fixity, String operator) {
        if (type == null || operator == null) return null;
        Handler exact = handlers.get(new Key(type, fixity, operator));
        if (exact != null) return exact;
        Class<?> javaType = type.javaType();
        while (javaType != null) {
            Handler inherited = handlers.get(new Key(Type.of(javaType), fixity, operator));
            if (inherited != null) return inherited;
            for (Class<?> contract : javaType.getInterfaces()) {
                Handler interfaceHandler = handlers.get(new Key(
                        Type.of(contract), fixity, operator));
                if (interfaceHandler != null) return interfaceHandler;
            }
            javaType = javaType.getSuperclass();
        }
        return handlers.get(new Key(Type.any(), fixity, operator));
    }

    private void registerBuiltins() {
        Type number = Type.of(Number.class);
        addNumeric("+", (a,b) -> a+b, (a,b) -> a+b);
        addNumeric("-", (a,b) -> a-b, (a,b) -> a-b);
        addNumeric("*", (a,b) -> a*b, (a,b) -> a*b);
        addNumeric("/", (a,b) -> a/b, (a,b) -> a/b);
        addNumeric("%", (a,b) -> a%b, (a,b) -> a%b);
        for (String op : List.of("==", "!="))
            addDefault(Type.any(), Operator.INFIX, op, (vm, expr, args) -> {
                Object a=args.get(0).get(), b=args.get(1).get();
                return op.equals("==") ? Objects.equals(a,b) : !Objects.equals(a,b);
            });
        addComparison("<", c -> c < 0);
        addComparison("<=", c -> c <= 0);
        addComparison(">", c -> c > 0);
        addComparison(">=", c -> c >= 0);
        addDefault(Type.of(String.class), Operator.INFIX, "+",
                (vm, expr, args) -> stringify(args.get(0).get())+stringify(args.get(1).get()));
        addDefault(Type.of(String.class), Operator.INFIX, "<",
                (vm, expr, args) -> compare(args.get(0).get(),args.get(1).get())<0);
        addDefault(Type.of(String.class), Operator.INFIX, ">",
                (vm, expr, args) -> compare(args.get(0).get(),args.get(1).get())>0);
        addDefault(Type.of(Boolean.class), Operator.PREFIX, "!",
                (vm, expr, args) -> !truthy(args.get(0).get()));
        addDefault(Type.of(Boolean.class), Operator.INFIX, "&&",
                (vm, expr, args) -> truthy(args.get(0).get()) && truthy(args.get(1).get()));
        addDefault(Type.of(Boolean.class), Operator.INFIX, "||",
                (vm, expr, args) -> truthy(args.get(0).get()) || truthy(args.get(1).get()));
        addDefault(Type.of(Number.class), Operator.PREFIX, "+",
                (vm, expr, args) -> args.get(0).get());
        addDefault(Type.of(Number.class), Operator.PREFIX, "-",
                (vm, expr, args) -> negate(args.get(0).get()));
        addDefault(Type.of(Number.class), Operator.PREFIX, "~",
                (vm, expr, args) -> ~number(args.get(0).get()).longValue());
        addDefault(Type.named("ReferenceValue"), Operator.INFIX, "=", (vm, expr, args) -> {
            Object value = args.get(1).get();
            Object reference = args.get(0).get();
            if (!(reference instanceof ReferenceValue ref))
                throw new RuntimeException("Left operand of '=' is not a Ref");
            if (value instanceof ReferenceValue source) ref.refCopy(source); else ref.set(value);
            return value;
        });
    }

    @FunctionalInterface
    private interface NumericOperation { double apply(double a, double b); }
    @FunctionalInterface
    private interface IntegerOperation { long apply(long a, long b); }
    @FunctionalInterface
    private interface Comparison { boolean test(int value); }

    private void addNumeric(String operator, NumericOperation floating, IntegerOperation integer) {
        addDefault(Type.of(Number.class), Operator.INFIX, operator, (vm, expr, args) -> {
            Number left = number(args.get(0).get());
            Number right = number(args.get(1).get());
            boolean integral = !(left instanceof Float || left instanceof Double)
                    && !(right instanceof Float || right instanceof Double);
            if (integral)
                return Long.valueOf(integer.apply(left.longValue(), right.longValue()));
            return Double.valueOf(floating.apply(left.doubleValue(), right.doubleValue()));
        });
    }

    private void addComparison(String operator, Comparison comparison) {
        addDefault(Type.of(Number.class), Operator.INFIX, operator, (vm, expr, args) ->
                comparison.test(compare(args.get(0).get(), args.get(1).get())));
        addDefault(Type.of(String.class), Operator.INFIX, operator, (vm, expr, args) ->
                comparison.test(compare(args.get(0).get(), args.get(1).get())));
    }

    private static Number number(Object value) {
        if (value instanceof Number n) return n;
        throw new RuntimeException("Expected number, got "+stringify(value));
    }
    private static Object negate(Object value) {
        Number n=number(value);
        return n instanceof Float || n instanceof Double ? -n.doubleValue() : -n.longValue();
    }
    private static int compare(Object a,Object b) {
        if(a instanceof Number x && b instanceof Number y)
            return Double.compare(x.doubleValue(),y.doubleValue());
        if(a instanceof String x && b instanceof String y) return x.compareTo(y);
        throw new RuntimeException("Values are not comparable");
    }
    private static boolean truthy(Object value) {
        if(value==null) return false;
        if(value instanceof Boolean b) return b;
        if(value instanceof Number n) return n.doubleValue()!=0;
        if(value instanceof String s) return !s.isEmpty();
        return true;
    }
    private static String stringify(Object value) { return value==null?"null":String.valueOf(value); }
}
