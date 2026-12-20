package com.lang.interpreter.value;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** A variable slot whose binding can be copied or replaced independently. */
public final class ReferenceValue implements Value {
    private static final class Target {
        Object value;
        Target(Object value) { this.value = value; }
    }
    private Target target;
    private Supplier<Object> getter;
    private Consumer<Object> setter;

    public ReferenceValue(Object value) { target = new Target(value); }
    public ReferenceValue(Supplier<Object> getter, Consumer<Object> setter) {
        this.getter = Objects.requireNonNull(getter);
        this.setter = Objects.requireNonNull(setter);
    }
    private ReferenceValue(Target target) { this.target = target; }
    public ReferenceValue copy() {
        return getter == null ? new ReferenceValue(target) : new ReferenceValue(getter, setter);
    }
    public void refCopy(ReferenceValue source) {
        Objects.requireNonNull(source);
        getter = source.getter;
        setter = source.setter;
        target = source.target;
    }
    public void set(Object value) {
        if (setter != null) setter.accept(value);
        else { target = new Target(value); getter = null; }
    }
    public Object get() { return getter == null ? target.value : getter.get(); }
    @Override public String getTypeName() { return "ReferenceValue"; }
    @Override public Object unwrap() { return get(); }
}
