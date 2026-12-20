package com.lang.analyzer;

public enum AnalyzingErrorCode {

    UNRESOLVED_SYMBOL("Symbol '%s' could not be resolved"),
    UNRESOLVED_MEMBER("Member '%s' not found in class '%s'"),
    UNRESOLVED_VARIABLE_TYPE("Type of variable '%s' could not be inferred"),
    UNRESOLVED_PARAMETER_TYPE("Type of parameter '%s' could not be resolved"),
    UNRESOLVED_BOUND("Bound of type parameter '%s' could not be resolved"),
    UNRESOLVED_SUPER("Super type '%s' could not be resolved"),

    MEMBER_ACCESS_ON_NON_CLASS("Cannot access member on non-class type '%s'"),
    NOT_CALLABLE("Symbol of type '%s' is not callable"),
    AMBIGUOUS_MEMBER("Member '%s' is ambiguous between '%s' and '%s'"),

    CONDITION_MUST_BE_BOOL("Condition must be Bool, found '%s'"),
    BREAK_OUTSIDE_LOOP("break can only be used inside a loop"),
    CONTINUE_OUTSIDE_LOOP("continue can only be used inside a loop"),
    RETURN_TYPE_MISMATCH("Return type mismatch: expected '%s', found '%s'"),

    INCOMPATIBLE_VARIABLE_INITIALIZER("Initializer of variable '%s' has type '%s' but '%s' was expected"),
    NULLABLE_VALUE_FOR_NONNULL("Nullable value cannot be assigned to nonnull '%s'"),
    ARGUMENT_TYPE_MISMATCH("Argument of type '%s' is not assignable to parameter '%s' of type '%s'"),
    TOO_MANY_ARGUMENTS("Too many arguments in call"),
    MISSING_ARGUMENT("Missing argument for parameter '%s'"),
        TYPE_ARGUMENT_COUNT_MISMATCH("Callable '%s' expects %d type argument(s), found %d"),
    TYPE_ARGUMENT_BOUND_MISMATCH("Type argument '%s' does not satisfy bound '%s' for '%s'"),
    CANNOT_INFER_TYPE_ARGUMENT("Could not infer type argument for '%s' in call to '%s'"),
    UNRESOLVED_TYPE_ARGUMENT("Type argument '%s' could not be resolved"),

    UNRESOLVED_OPERATOR("Operator '%s' with %d operand(s) could not be resolved"),
    INACCESSIBLE_MEMBER("Member '%s' is private in class '%s'"),

    INVALID_ASSIGNMENT_TARGET("Invalid assignment target: '%s' is a %s"),
    CANNOT_ASSIGN_FINAL("Cannot assign to final '%s'"),
    INVALID_ASSIGNMENT_ARITY("Assignment requires exactly two operands"),
    INCOMPATIBLE_ASSIGNMENT("Cannot assign a value of type '%s' to '%s' of type '%s'"),

    CALLEE_USED_AS_VALUE("'%s' is a %s and must be called; it cannot be used as a value"),

    DUPLICATED_METHOD("Method '%s' is already declared in scope '%s'"),
    DUPLICATED_FIELD("Field '%s' is duplicated in scope '%s'"),
    FIELD_SHADOWING("Field %s in class %s shadows inherited field from %s"),
    DUPLICATED_OPERATOR("Operator '%s' is already declared in this fixity in scope '%s'"),
    INVALID_OPERATOR_ARITY("Operator '%s' declared in '%s' scope expects %d explicit operand(s), found %d"),
    INVALID_OVERRIDE("Return type '%s' of callable '%s' is incompatible with inherited return type '%s'"),
    INVALID_OVERRIDE_SIGNATURE("Override of '%s' must preserve the inherited parameter types"),
    INVALID_OVERRIDE_VISIBILITY("Override of '%s' cannot reduce visibility from public to private"),
    INVALID_OVERRIDE_NULLABILITY("Override of '%s' cannot weaken a nonnull return contract"),
    NULLABLE_CLASS_EXTENDS_NONNULL("Nullable class '%s' cannot extend nonnull class '%s'"),
    CIRCULAR_INHERITANCE("Circular inheritance detected: class '%s' extends '%s'"),
    REDUNDANT_SUPERCLASS("Superclass '%s' is already inherited through '%s'");

    public static final String TAG = "ANALYZER";

    private final String message;

    AnalyzingErrorCode(String message) { this.message = message; }

    public String format(Object... args) { return String.format(message, args); }

    public String getMessage() { return message; }

    public String getTag() { return TAG; }
}