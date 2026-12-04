# Dev-Lang — Syntax and semantics

This document describes the syntax currently accepted by the parser and the
operator and runtime behavior used by the compiler.

## Declarations

Top-level declarations are classes, fields, methods, and operators. Top-level
fields and methods are global members without a declaring class.

### Classes

A class has a constructor parameter list, optional type parameters, optional
supertypes, and a body (or a trailing semicolon when it has no members):

```text
class Box::<T>(value: T) : Stringfiable() {
    field content: T -> value;

    method get(): T {
        return content;
    };
};
```

Type parameters use `::<...>` and introduce bounds with `:`. Multiple bounds
are separated by `&`. A bound may itself be parameterized; its arguments are
types, not new type parameter declarations:

```text
class Container::<T: Stringfiable>(value: T);
class ComparableContainer::<T: Comparable::<String>>(value: T);
class MultiBound::<T: Stringfiable & Comparable::<String>>(value: T);
```

Supertypes are constructor calls separated by `&`, for example
`: Base(value) & Printable()`. Members may be fields, methods, or operators.
The trailing semicolon after a class body is optional.

### Variables

`field` declares a class field or top-level variable; `let` declares a local
variable. Both accept an optional type and an optional initializer, introduced
by `->`:

```text
field count: Int -> 0;
let next: Int -> count + 1;
let value -> null;
```

For top-level variables and class fields, an omitted type is inferred during
registration only when the initializer is a literal. Other initializers require
an explicit type; local `let` declarations can still infer from expressions.

`ClassName.fieldName` looks only for a member declared directly in the named
class. To access an inherited member, use an instance expression. The class
name is a lookup qualifier, not a static field or an implicit singleton.

An assignment expression uses `=` as an operator:

```text
count = (count - 1);
```

The generic assignment operator declared for `Any` updates the left-hand
`Value` cell with the result. References that share that cell observe the
updated value. A more specific applicable operator can provide custom
assignment behavior.

### Methods

Methods take named, typed parameters and may specify a return type. Generic
methods use the same `::<...>` syntax as classes:

```text
method first::<T, U>(value: T, fallback: U): T {
    return value;
};
```

A method declaration may end with `;` instead of a body. This form is used
for declarations supplied externally. It does not generate a function body,
but a class method declared this way remains in the class vtable. Its exported
C symbol must be provided by a linked library. A top-level method declaration
without a body is emitted as an external C prototype and likewise requires a
linked implementation.

Class methods can be overloaded when their parameter types differ. Calls are
resolved against the argument types, and duplicate method signatures are
reported during analysis after parameter types have been resolved.

Members declared `private` can only be accessed from within the class that
declares them; this also applies to other instances of that class, but not to
subclasses. Members declared `public` or without an access modifier are
accessible from any class.

Declarations also accept `nonnull` and `nullable` modifiers. Visibility
defaults to `public`, and nullability defaults to `nullable`. On a class these
modifiers describe its instances; on a field they describe its value; on a
method or operator they describe its return value. Conflicting visibility or
nullability modifiers are rejected. The analyzer rejects nullable values
returned from `nonnull` methods/operators and assigned to `nonnull` fields;
declaring a class `nonnull` also prevents `null` from being used as that class
type:

```text
nonnull class RequiredValue();
nonnull field name: String;
nullable method findName(): String;
```

### Operators

Global operator declarations explicitly name every operand: one for prefix or
postfix operators and two for infix operators. Class operators use the left
operand as their implicit `this`, so only an infix class operator declares a
parameter:

```text
operator prefix !(value: Bool): Bool;
operator infix +(left: Int, right: Int): Int;
operator postfix ?(value: A): Bool;

class Number() {
    operator prefix -(): Number;
    operator infix +(right: Number): Number;
    operator postfix !(): Bool;
};
```

Operator symbols are composed from `+`, `-`, `*`, `/`, `%`, `=`, `!`, `<`,
`>`, `&`, `|`, `?`, and `~`. Operators can also be declared without a body by
ending the declaration with `;`; declarations without bodies do not generate
C implementations, but their operator slots remain present. Their exported C
symbols must be provided by a linked library.

Global operators are declared at top level and receive every operand
explicitly. Class operators use the left operand as their implicit `this`:
prefix and postfix declarations therefore have no explicit parameters, while
infix declarations have only the right operand as a parameter. Class operators
and their supertypes are considered before applicable global operators. For a
null value with a known static type, lookup first uses that static type; this
lets a typed null use an applicable class operator before a global one.

## Statements and expressions

Blocks contain statements. Supported control-flow statements are `if`/`else`,
`while`, `break`, `continue`, and `return`:

```text
if (count > 0) {
    count = (count - 1);
} else {
    return;
}

while (count < 10) {
    count = (count + 1);
}
```

`if` and `while` bodies may also use `-> statement;` instead of a block.
`return;` returns without an expression; `return expression;` returns a value.

Expressions include `null`, booleans, integer, floating-point, and string
literals; names; parenthesized expressions; function calls; member access;
and prefix, infix, or postfix operators:

```text
let result: Int -> calculate::<Int>(2).value + 1;
let empty: A -> null;
if (!isNull(empty)) {
    println("not null");
}
```

Generic types use `Type::<T1, T2>` (for example `Map::<String, Int>`), and
generic calls use `function::<T1, T2>(...)`. Generic operator type arguments
can follow the operator symbol using `::<...>`.

All infix operators currently have the same precedence and associate from
left to right. Prefix operators bind before infix parsing. Operator
declarations determine the meaning of operator symbols; `?` is a postfix
operator when used after an expression, not a ternary conditional.

`isNull(value)` is declared as an external function in the example
[`tests/stub.lang`](tests/stub.lang) and implemented by the runtime. It tests
whether a value is null, including a null runtime reference. A postfix `?`
null check is not hard-coded: it must be provided by an applicable operator
declaration.

## Runtime declarations and stubs

The runtime provides primordial classes such as `Any`, `Void`,
`Stringfiable`, `Bool`, `Int`, `Float`, and `String`. The `null` literal has
type `Void` and can be assigned to reference types. Their runtime
implementations and extension slots are not emitted from source declarations.

Pass a declarations-only file with `--stub <file.lang>` to make its classes
and top-level methods available as external symbols during code generation,
without emitting implementations for those declarations. For example:

```sh
printf 'generate tests/test.lang --stub tests/stub.lang --out codegen/tests\nexit\n' \
  | java -jar target/dev-lang.jar
```

Use `file <source.lang> --stub <file.lang>` to parse, register, and
semantically analyze source declarations against an external symbol stub.

The generic analysis fixture can be checked with:

```sh
java -jar target/dev-lang.jar file tests/generics.lang --stub tests/stub.lang
```

The fixture also checks that a class's own field and method hide same-named
members inherited from multiple superclasses, through both `this.member` and
unqualified access. Class-qualified accesses verify direct lookup on the
named class, even when it overrides declarations at multiple superclass
levels.

`tests/generics_invalid.lang` checks wrong type-argument counts and bounds,
including multiple supertypes with inherited method/field access. It should
filter overloads to applicable signatures before diagnosing ambiguity. It
covers same-signature members declared by direct superclasses at the same
inheritance level, multiple applicable overloads, and a child override that
resolves an inherited method ambiguity.
It also verifies that class-qualified field and method access does not find
members declared only in superclasses, and checks private-member diagnostics.
Wrong method arity reports available signatures as “Did you mean ...?”
The valid fixture checks that inherited generic member types are preserved
through instance access across a multi-level superclass chain.

```sh
java -jar target/dev-lang.jar file tests/generics_invalid.lang --stub tests/stub.lang
```

The global-member analysis fixture can be checked with:

```sh
java -jar target/dev-lang.jar file tests/globals.lang --stub tests/stub.lang
```

`tests/globals_duplicates.lang` intentionally declares duplicate global
members and should report duplicate-field and duplicate-method diagnostics.
