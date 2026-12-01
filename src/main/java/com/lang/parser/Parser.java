package com.lang.parser;

import static com.lang.parser.ParsingErrorCode.*;
import static com.lang.token.Token.*;

import com.lang.ast.*;
import com.lang.token.*;
import com.lang.unit.CompilationUnit;
import com.lang.util.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class Parser {
    private static final Set<String> DEFAULT_STMT_RECOVERY = Set.of(
            "let", "if", "while", "break", "continue", "return");
    private static final Set<String> DEFAULT_MEMBER_RECOVERY = Set.of(
            "method", "field", "operator", "}",
            "public", "private");
    private static final Set<String> DEFAULT_TOPLEVEL_RECOVERY = Set.of(
            "class", "public", "private");

    private static final int[] DEFAULT_OPERATOR_TYPE = {
            PLUS, MINUS, STAR, SLASH, PERCENT,
            EQUALS, BANG, LANGLE, RANGLE, AMP, BAR, QUESTION, TILDE
    };

    private static final int[] DEFAULT_PRIMARY_TYPE = {
            NULL, BOOL, INT, FLOAT, STRING, IDENTIFIER, LPAREN
    };

    private final TokenStream stream;
    private final CompilationUnit unit;

    public Parser(TokenStream stream, CompilationUnit unit) {
        this.stream = stream;
        this.unit = unit;
        if (stream == null)
            throw new IllegalArgumentException("TokenStream cannot be null");
        stream.setFilter(t -> {
            if (t.is(COMMENT)) {
                unit.addComment(new Comment(t.lexeme, t.position));
                return false;
            }
            return true;
        });
    }

    public CompilationUnit parse() {
        program();
        return unit;
    }

    private void err(ParsingErrorCode code, Positioned p, Object... args) {
        Position pos = p != null ? p.getPosition()
                : (stream.peek() != null ? stream.peek().position : null);
        unit.addDiagnostic(TAG, Diagnostic.error(pos, code.format(args)));
    }

    private Token expect(int type) {
        Token t = stream.peek();
        if (t != null && t.is(type))
            return stream.advance();
        err(EXPECTED_TOKEN, t, Token.typeName(type), Token.typeName(t != null ? t.type : Token.UNDEFINED));
        return Token.of(type, "", t != null ? t.position : Position.UNKNOWN);
    }

    private Token expect(String lexeme) {
        Token t = stream.peek();
        if (t != null && t.lexemeEquals(lexeme))
            return stream.advance();
        err(EXPECTED_TOKEN, t, "\"" + lexeme + "\"", Token.typeName(t != null ? t.type : Token.UNDEFINED));
        return Token.of(IDENTIFIER, lexeme, t != null ? t.position : Position.UNKNOWN);
    }

    private Identifier expectIdentifier() {
        Token t = stream.peek();
        if (t != null && t.is(IDENTIFIER)) {
            stream.advance();
            return new Identifier(t.lexeme, t.position);
        }
        err(EXPECTED_TOKEN, t, "IDENTIFIER", Token.typeName(t != null ? t.type : Token.UNDEFINED));
        return new Identifier("", t != null ? t.position : Position.UNKNOWN);
    }

    private void semicolon() {
        if (stream.match(SEMICOLON))
            return;
        Token t = stream.peek();
        err(EXPECTED_TOKEN, t, ";", Token.typeName(t != null ? t.type : Token.UNDEFINED));
    }

    private void synchronizeAfter(Set<String> recoveryPoints) {
        while (!stream.isAtEnd() && !stream.check(EOF)) {
            if (stream.match(SEMICOLON))
                return;
            for (String lex : recoveryPoints)
                if (stream.check(lex))
                    return;
            stream.advance();
        }
    }

    private Position pos(Positioned p) { return p.getPosition(); }

    private Position between(Positioned a, Positioned b) { return Position.between(a.getPosition(), b.getPosition()); }

    private Position span(Token start, Positioned end) {
        Positioned e = end != null ? end : stream.previous();
        return Position.between(start.position, e.getPosition());
    }

    private void program() {
        while (!stream.isAtEnd() && !stream.check(EOF)) {
            try {
                List<Modifier> mods = modifierList();

                if (stream.check("class")) {
                    unit.addClass(classDecl(mods));
                } else if (stream.check("field")) {
                    unit.addField(fieldDecl(mods));
                } else if (stream.check("method")) {
                    unit.addMethod(methodDecl(mods));
                } else if (stream.check("operator")) {
                    unit.addOperator(operatorDecl(mods));
                } else {
                    err(EXPECTED_TOKEN, stream.peek(),
                            "class, field, method or operator",
                            Token.typeName(stream.peek().type));
                    synchronizeAfter(DEFAULT_TOPLEVEL_RECOVERY);
                    continue;
                }

                semicolon();
            } catch (RuntimeException e) {
                err(PARSER_ERROR, stream.peek(), "parser: " + e.getMessage());
                synchronizeAfter(DEFAULT_TOPLEVEL_RECOVERY);
            }
        }
    }

    private List<Modifier> modifierList() {
        List<Modifier> result = new ArrayList<>();
        while (Modifier.type(stream.peek().lexeme) != 0)
            result.add(modifier());
        return result;
    }

    private Modifier modifier() {
        Token t = stream.peek();
        int type = Modifier.type(t.lexeme);
        stream.advance();
        return new Modifier(type, t.position);
    }

    private ClassDecl classDecl(List<Modifier> modifiers) {
        Token start = expect("class");
        Identifier name = expectIdentifier();

        List<TypeParameterDecl> typeParameters = new ArrayList<>();
        if (stream.matchSequence(COLON, COLON)) {
            expect(LANGLE);
            typeParameters = stream.check(RANGLE)
                    ? new ArrayList<>()
                    : typeParameterList();
            expect(RANGLE);
        }

        expect(LPAREN);
        List<ParameterDecl> parameters = stream.check(RPAREN)
                ? new ArrayList<>()
                : parameterList();
        expect(RPAREN);

        List<SuperDecl> supers = stream.match(COLON)
                ? superList()
                : new ArrayList<>();

        List<MemberDecl> members = new ArrayList<>();
        if (stream.match(LBRACE)) {
            members = memberList();
            expect(RBRACE);
        }

        return new ClassDecl(modifiers, name, parameters, supers, typeParameters,
                members, between(start, stream.previous()));
    }

    private List<MemberDecl> memberList() {
        List<MemberDecl> members = new ArrayList<>();
        while (!stream.isAtEnd() && !stream.check(RBRACE) && !stream.check(EOF)) {
            try {
                List<Modifier> mods = modifierList();

                MemberDecl member;
                if (stream.check("method")) {
                    member = methodDecl(mods);
                } else if (stream.check("field")) {
                    member = fieldDecl(mods);
                } else if (stream.check("operator")) {
                    member = operatorDecl(mods);
                } else {
                    err(EXPECTED_MEMBER, stream.peek());
                    synchronizeAfter(DEFAULT_MEMBER_RECOVERY);
                    continue;
                }
                members.add(member);
                semicolon();
            } catch (RuntimeException e) {
                err(PARSER_ERROR, stream.peek(), "parser: " + e.getMessage());
                synchronizeAfter(DEFAULT_MEMBER_RECOVERY);
            }
        }
        return members;
    }

    private FieldDecl fieldDecl(List<Modifier> modifiers) {
        Token start = expect("field");
        Identifier name = expectIdentifier();

        Typed type = null;
        Expr value = null;
        if (stream.match(COLON))
            type = type();
        if (stream.matchSequence(MINUS, RANGLE))
            value = expr();
        return new FieldDecl(modifiers, name, type, value, between(start, stream.previous()));
    }

    private MethodDecl methodDecl(List<Modifier> modifiers) {
        Token start = expect("method");
        Identifier name = expectIdentifier();

        List<TypeParameterDecl> typeParameters = new ArrayList<>();
        if (stream.matchSequence(COLON, COLON)) {
            expect(LANGLE);
            typeParameters = stream.check(RANGLE)
                    ? new ArrayList<>()
                    : typeParameterList();
            expect(RANGLE);
        }

        expect(LPAREN);
        List<ParameterDecl> parameters = stream.check(RPAREN)
                ? new ArrayList<>()
                : parameterList();
        expect(RPAREN);

        Typed type = stream.match(COLON) ? type() : null;

        BlockStmt body = stream.check(LBRACE) ? block() : null;

        return new MethodDecl(modifiers, name, type, typeParameters, parameters,
                body, span(start, body != null ? body : stream.previous()));
    }

    private OperatorDecl operatorDecl(List<Modifier> modifiers) {
        Token start = expect("operator");

        int fixity;
        if (stream.match("prefix")) {
            fixity = Operator.PREFIX;
        } else if (stream.match("infix")) {
            fixity = Operator.INFIX;
        } else if (stream.match("postfix")) {
            fixity = Operator.POSTFIX;
        } else {
            err(EXPECTED_TOKEN, stream.peek(), "prefix", "infix", "postfix");
            fixity = Operator.NONE;
        }

        Token opFirst = stream.peek();
        String opLexeme;
        if (opFirst != null && opFirst.is(DEFAULT_OPERATOR_TYPE)) {
            StringBuilder sb = new StringBuilder();
            while (stream.peek() != null && stream.peek().is(DEFAULT_OPERATOR_TYPE)) {
                sb.append(stream.advance().lexeme);
            }
            opLexeme = sb.toString();
        } else {
            err(UNEXPECTED_TOKEN, opFirst, "Expected operator symbol");
            opLexeme = "";
        }

        List<TypeParameterDecl> typeParameters = new ArrayList<>();
        if (stream.matchSequence(COLON, COLON)) {
            expect(LANGLE);
            typeParameters = stream.check(RANGLE)
                    ? new ArrayList<>()
                    : typeParameterList();
            expect(RANGLE);
        }

        expect(LPAREN);
        List<ParameterDecl> parameters = stream.check(RPAREN)
                ? new ArrayList<>()
                : parameterList();
        expect(RPAREN);

        Typed type = stream.match(COLON) ? type() : null;
        BlockStmt body = stream.check(LBRACE) ? block() : null;
        Operator op = new Operator(opLexeme, pos(start));
        return new OperatorDecl(modifiers, fixity, parameters, op, type, body,
                typeParameters, span(start, body != null ? body : stream.previous()));
    }

    private ParameterDecl parameter() {
        Token nameTok = stream.peek();
        Identifier name;
        if (nameTok != null && nameTok.is(IDENTIFIER)) {
            stream.advance();
            name = new Identifier(nameTok.lexeme, nameTok.position);
        } else {
            name = new Identifier("", nameTok != null ? nameTok.position : Position.UNKNOWN);
            err(EXPECTED_PARAM, nameTok);
        }

        Typed type = null;
        if (stream.match(COLON))
            type = type();
        Position position = type != null ? type.getPosition() : pos(name);
        return new ParameterDecl(name, type, position);
    }

    private List<ParameterDecl> parameterList() {
        List<ParameterDecl> params = new ArrayList<>();
        do {
            params.add(parameter());
        } while (stream.match(COMMA));
        return params;
    }

    private List<SuperDecl> superList() {
        List<SuperDecl> supers = new ArrayList<>();
        while (true) {
            Typed type = type();
            List<Expr> args = new ArrayList<>();
            if (stream.match(LPAREN)) {
                if (!stream.check(RPAREN))
                    args = argumentList();
                expect(RPAREN);
            }
            supers.add(new SuperDecl(type, args, pos(type)));
            if (stream.check(AMP)) {
                stream.advance();
                continue;
            }
            break;
        }
        return supers;
    }

    private TypeParameterDecl typeParameter() {
        Identifier name = expectIdentifier();
        List<Typed> bounds = null;
        if (stream.match(COLON))
            bounds = boundList();
        Positioned end = (bounds != null && !bounds.isEmpty())
                ? bounds.get(bounds.size() - 1)
                : name;
        return new TypeParameterDecl(name, bounds,
                Position.between(name.getPosition(), end.getPosition()));
    }

    private List<TypeParameterDecl> typeParameterList() {
        List<TypeParameterDecl> params = new ArrayList<>();
        do {
            params.add(typeParameter());
        } while (stream.match(COMMA));
        return params;
    }

    private List<Typed> boundList() {
        List<Typed> bounds = new ArrayList<>();
        do {
            bounds.add(type());
        } while (stream.match(AMP));
        return bounds;
    }

    private Typed type() {
        Token nameTok = stream.peek();
        Identifier name;
        if (nameTok != null && nameTok.is(IDENTIFIER)) {
            stream.advance();
            name = new Identifier(nameTok.lexeme, nameTok.position);
        } else {
            name = new Identifier("", nameTok != null ? nameTok.position : Position.UNKNOWN);
            err(EXPECTED_TYPE, nameTok);
            return new RefTyped(name, name.getPosition());
        }
        if (stream.matchSequence(COLON, COLON)) {
            expect(LANGLE);
            List<Typed> args = stream.check(RANGLE) ? new ArrayList<>() : typeArgumentList();
            expect(RANGLE);
            return new ParameterizedRefTyped(name, args,
                    Position.between(nameTok.position, stream.previous().position));
        }
        return new RefTyped(name, pos(nameTok));
    }

    private List<Typed> typeArgumentList() {
        List<Typed> args = new ArrayList<>();
        do {
            args.add(type());
        } while (stream.match(COMMA));
        return args;
    }

    private BlockStmt block() {
        Token start = expect(LBRACE);
        List<Stmt> statements = new ArrayList<>();
        while (!stream.isAtEnd() && !stream.check(RBRACE) && !stream.check(EOF)) {
            try {
                Stmt s = stmt();
                if (s != null)
                    statements.add(s);
            } catch (RuntimeException e) {
                err(PARSER_ERROR, stream.peek(), "parser: " + e.getMessage());
                synchronizeAfter(DEFAULT_STMT_RECOVERY);
            }
        }
        Token end = expect(RBRACE);
        return new BlockStmt(statements, Position.between(start.position, end.position));
    }

    private Stmt stmt() {
        if (stream.check("let"))
            return letDecl();
        if (stream.check("if"))
            return ifStmt();
        if (stream.check("while"))
            return whileStmt();
        if (stream.match("break")) {
            Token t = stream.previous();
            semicolon();
            return new BreakStmt(pos(t));
        }
        if (stream.match("continue")) {
            Token t = stream.previous();
            semicolon();
            return new ContinueStmt(pos(t));
        }
        if (stream.match("return")) {
            Token t = stream.previous();
            Expr value = null;
            Position position = pos(t);
            if (stream.check(SEMICOLON)) {
                semicolon();
            } else {
                value = expr();
                semicolon();
                position = between(t, value);
            }
            return new ReturnStmt(value, position);
        }
        if (stream.check(LBRACE))
            return block();
        return exprStmt();
    }

    private LetStmt letDecl() {
        Token start = expect("let");
        Identifier name = expectIdentifier();
        Typed type = null;
        Expr value = null;
        if (stream.match(COLON))
            type = type();
        if (stream.matchSequence(MINUS, RANGLE))
            value = expr();
        semicolon();
        return new LetStmt(name, type, value,
                Position.between(start.position, stream.previous().position));
    }

    private IfStmt ifStmt() {
        Token start = expect("if");
        expect(LPAREN);
        Expr condition = expr();
        expect(RPAREN);
        Stmt thenBranch = stmt();
        Stmt elseBranch = null;
        if (stream.match("else"))
            elseBranch = stmt();
        Stmt endBranch = elseBranch != null ? elseBranch : thenBranch;
        return new IfStmt(condition, thenBranch, elseBranch,
                Position.between(start.position, endBranch.getPosition()));
    }

    private WhileStmt whileStmt() {
        Token start = expect("while");
        expect(LPAREN);
        Expr condition = expr();
        expect(RPAREN);
        Stmt body = stmt();
        return new WhileStmt(condition, body,
                Position.between(start.position, body.getPosition()));
    }

    private ExprStmt exprStmt() {
        Token start = stream.peek();
        Expr expression = expr();
        semicolon();
        return new ExprStmt(expression,
                expression != null ? pos(expression)
                        : (start != null ? start.position : Position.UNKNOWN));
    }

    private Expr expr() { return infix(); }

    private Expr infix() {
        Expr left = prefix();
        while (true) {
            Token t = stream.peek();
            if (t == null || !t.is(DEFAULT_OPERATOR_TYPE))
                break;

            StringBuilder sb = new StringBuilder();
            Token tk;
            while ((tk = stream.peek()) != null && tk.is(DEFAULT_OPERATOR_TYPE))
                sb.append(stream.advance().lexeme);
            String opLexeme = sb.toString();

            List<Typed> typeArguments = null;
            if (stream.matchSequence(COLON, COLON)) {
                expect(LANGLE);
                typeArguments = stream.check(RANGLE) ? new ArrayList<>() : typeArgumentList();
                expect(RANGLE);
            }

            Token next = stream.peek();
            if (next != null && (next.is(DEFAULT_PRIMARY_TYPE) || next.is(DEFAULT_OPERATOR_TYPE))) {
                Expr right = prefix();
                Operator op = new Operator(opLexeme, pos(t));
                left = new OperatorExpr(Operator.INFIX, List.of(left, right), op,
                        typeArguments, between(left, right));
            } else {
                Operator op = new Operator(opLexeme, pos(t));
                left = new OperatorExpr(Operator.POSTFIX, List.of(left), op,
                        typeArguments, between(left, t));
            }
        }
        return left;
    }

    private Expr prefix() {
        Token first = stream.peek();
        if (first != null && first.is(DEFAULT_OPERATOR_TYPE)) {
            StringBuilder sb = new StringBuilder();
            while (stream.peek() != null && stream.peek().is(DEFAULT_OPERATOR_TYPE))
                sb.append(stream.advance().lexeme);
            String opLexeme = sb.toString();

            List<Typed> typeArguments = null;
            if (stream.matchSequence(COLON, COLON)) {
                expect(LANGLE);
                typeArguments = stream.check(RANGLE) ? new ArrayList<>() : typeArgumentList();
                expect(RANGLE);
            }

            Token next = stream.peek();
            if (next == null || (!next.is(DEFAULT_PRIMARY_TYPE)
                    && !next.is(DEFAULT_OPERATOR_TYPE))) {
                Identifier ghost = new Identifier("",
                        next != null ? next.position : Position.UNKNOWN);
                RefExpr operand = new RefExpr(ghost, ghost.getPosition());
                Operator op = new Operator(opLexeme, pos(first));
                return new OperatorExpr(Operator.PREFIX, List.of(operand), op,
                        typeArguments, between(first, operand));
            }
            Expr right = prefix();
            Operator op = new Operator(opLexeme, pos(first));
            return new OperatorExpr(Operator.PREFIX, List.of(right), op, typeArguments,
                    between(first, right));
        }
        return postfix();
    }

    private Expr postfix() {
        Expr expr = primary();
        while (true) {
            Token t = stream.peek();
            if (t == null)
                break;

            if (t.is(DOT)) {
                stream.advance();
                Token nameTok = stream.peek();
                Identifier name;
                if (nameTok != null && nameTok.is(IDENTIFIER)) {
                    stream.advance();
                    name = new Identifier(nameTok.lexeme, nameTok.position);
                } else {
                    name = new Identifier("", nameTok != null ? nameTok.position : Position.UNKNOWN);
                    err(EXPECTED_TOKEN, nameTok, "IDENTIFIER",
                            Token.typeName(nameTok != null ? nameTok.type : Token.UNDEFINED));
                }
                MemberExpr me = new MemberExpr(expr, name,
                        Position.between(expr.getPosition(), name.getPosition()));
                expr = me;
                if (name.source == null || name.source.isEmpty())
                    return expr;
                continue;
            }

            if (t.is(LPAREN)) {
                stream.advance();
                List<Expr> args = new ArrayList<>();
                if (!stream.check(RPAREN))
                    args = argumentList();
                Token close = expect(RPAREN);
                expr = new CallExpr(expr, null, args,
                        Position.between(expr.getPosition(), close.position));
                continue;
            }

            if (stream.matchSequence(COLON, COLON)) {
                List<Typed> typeArgs = null;
                if (stream.match(LANGLE)) {
                    typeArgs = stream.check(RANGLE) ? new ArrayList<>() : typeArgumentList();
                    expect(RANGLE);
                }
                if (stream.check(LPAREN)) {
                    stream.advance();
                    List<Expr> args = new ArrayList<>();
                    if (!stream.check(RPAREN))
                        args = argumentList();
                    Token close = expect(RPAREN);
                    expr = new CallExpr(expr, typeArgs, args,
                            Position.between(expr.getPosition(), close.position));
                    continue;
                }
                err(EXPECTED_TOKEN, stream.peek(), "(", "::");
                break;
            }

            break;
        }
        return expr;
    }

    private Expr primary() {
        Token t = stream.peek();

        if (t == null || t.is(EOF)) {
            Identifier ghost = new Identifier("",
                    t != null ? t.position : Position.UNKNOWN);
            RefExpr r = new RefExpr(ghost, ghost.getPosition());
            return r;
        }

        if (t.is(NULL, BOOL, INT, FLOAT, STRING)) {
            stream.advance();
            int kind;
            switch (t.type) {
                case NULL:
                    kind = LiteralExpr.NULL;
                    break;
                case BOOL:
                    kind = LiteralExpr.BOOL;
                    break;
                case INT:
                    kind = LiteralExpr.INT;
                    break;
                case FLOAT:
                    kind = LiteralExpr.FLOAT;
                    break;
                case STRING:
                    kind = LiteralExpr.STRING;
                    break;
                default:
                    kind = LiteralExpr.NULL;
            }
            return new LiteralExpr(kind, t.lexeme, pos(t));
        }

        if (t.is(IDENTIFIER)) {
            stream.advance();
            return new RefExpr(new Identifier(t.lexeme, pos(t)), pos(t));
        }

        if (t.is(LPAREN)) {
            stream.advance();
            Expr inner = expr();
            Token close = expect(RPAREN);
            return new ParenthesizedExpr(inner, Position.between(t.position, close.position));
        }

        err(UNEXPECTED_TOKEN, t, t.lexeme);
        Identifier ghost = new Identifier("", t.position);
        return new RefExpr(ghost, ghost.getPosition());
    }

    private List<Expr> argumentList() {
        List<Expr> args = new ArrayList<>();
        do {
            args.add(expr());
        } while (stream.match(COMMA));
        return args;
    }

    public TokenStream getStream() { return stream; }

    public CompilationUnit getCompilationUnit() { return unit; }
}
