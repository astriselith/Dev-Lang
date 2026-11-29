package com.lang.ast;

import com.lang.util.Position;

public class LiteralExpr extends Expr {

	public static final int NULL = 0;
	public static final int BOOL = 1;
	public static final int INT = 3;
	public static final int FLOAT = 4;
	public static final int STRING = 5;

	public int type;
	public String value;

	public LiteralExpr() {
	}

	public LiteralExpr(int type, String value, Position position) {
		super(position);
		this.type = type;
		this.value = value;
	}

	public boolean isNull() {
		return type == NULL;
	}

	public boolean isBoolean() {
		return type == BOOL;
	}

	public boolean isInt() {
		return type == INT;
	}

	public boolean isFloat() {
		return type == FLOAT;
	}

	public boolean isString() {
		return type == STRING;
	}

	public String getTypeName() {
		switch (type) {
			case NULL:
				return "Null";
			case BOOL:
				return "Bool";
			case INT:
				return "Int";
			case FLOAT:
				return "Float";
			case STRING:
				return "String";
			default:
				return null;
		}
	}

	@Override
	public <T> T accept(ExprVisitor<T> visitor) {
		return visitor.visitLiteralExpr(this);
	}

	
}