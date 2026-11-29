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

    CONDITION_MUST_BE_BOOL("Condition must be Bool, found '%s'"),
    RETURN_TYPE_MISMATCH("Return type mismatch: expected '%s', found '%s'"),

    INCOMPATIBLE_VARIABLE_INITIALIZER(
            "Initializer of variable '%s' has type '%s' but '%s' was expected"),
    INCOMPATIBLE_PARAMETER_INITIALIZER(
            "Initializer of parameter '%s' has type '%s' but '%s' was expected"),

    ARGUMENT_TYPE_MISMATCH(
            "Argument of type '%s' is not assignable to parameter '%s' of type '%s'"),
    TOO_MANY_ARGUMENTS("Too many arguments in call"),
    MISSING_ARGUMENT("Missing argument for parameter '%s'"),

    REDEFINED_LOCAL("Local variable '%s' is already defined in this scope"),
    INVALID_ASSIGNMENT_TARGET("Invalid assignment target: '%s' is a %s"),
    CANNOT_ASSIGN_FINAL("Cannot assign to final '%s'"),
    INVALID_ASSIGNMENT_ARITY("Assignment requires exactly two operands"),
    INCOMPATIBLE_ASSIGNMENT(
            "Cannot assign a value of type '%s' to '%s' of type '%s'"),

    CALLEE_USED_AS_VALUE("'%s' is a %s and must be called; it cannot be used as a value"),

    BREAK_OUTSIDE_LOOP("break outside loop"),
    CONTINUE_OUTSIDE_LOOP("continue outside loop");

    public static final String TAG = "ANALYZER";

    private final String message;

    AnalyzingErrorCode(String message) {
        this.message = message;
    }

    public String format(Object... args) {
        return String.format(message, args);
    }

    public String getMessage() {
        return message;
    }

    public String getTag() {
        return TAG;
    }
}