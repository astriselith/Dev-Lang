package com.lang.parser;

import static com.lang.parser.ParsingErrorCode.*;
import static com.lang.token.Token.*;

import com.lang.ast.*;
import com.lang.token.*;
import com.lang.unit.CompilationUnit;
import com.lang.util.*;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

public class Parser {
    private static final Set<String> DEFAULT_STMT_RECOVERY = Set.of(
            "let", "if", "while", "break", "continue", "return");
    private static final Set<String> DEFAULT_MEMBER_RECOVERY = Set.of(
            "method", "field", "operator", "}",
            "public", "private", "final", "static");
    private static final Set<String> DEFAULT_TOPLEVEL_RECOVERY = Set.of(
            "class", "public", "private", "final", "static");

    private static final int[] DEFAULT_OPERATOR_TYPE = {
            PLUS, MINUS, STAR, SLASH, PERCENT,
            EQUALS, BANG, LANGLE, RANGLE, AMP, BAR, QUESTION, TILDE
    };

    private static final int[] DEFAULT_PRIMARY_TYPE = {
            NULL, BOOL, INT, FLOAT, STRING, IDENTIFIER, LPAREN
    };

    private final TokenStream stream;
    private final CompilationUnit unit;
    private final Deque<Node> owners = new ArrayDeque<>();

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

    private void pushNode(Node node) { if (node != null)
        owners.push(node); }

    private void popNode() { if (!owners.isEmpty())
        owners.pop(); }

    private <T extends Node> T pushNode(T node, Supplier<T> body) {
        owners.push(node);
        try {
            return body.get();
        } finally {
            popNode();
        }
    }

    private Node peekNode() { return owners.peek(); }

    @SuppressWarnings("unused")
    private void markNode() {
        Node top = peekNode();
        if (top != null)
            top.setComplete(true);
    }

    private void unmarkNode() {
        Node top = peekNode();
        if (top != null)
            top.setComplete(false);
    }

    private Token expect(int type) {
        Token t = stream.peek();
        if (t != null && t.is(type))
            return stream.advance();
        err(EXPECTED_TOKEN, t, Token.typeName(type), Token.typeName(t != null ? t.type : Token.UNDEFINED));
        unmarkNode();
        return Token.of(type, "", t != null ? t.position : Position.UNKNOWN);
    }

    private Token expect(String lexeme) {
        Token t = stream.peek();
        if (t != null && t.lexemeEquals(lexeme))
            return stream.advance();
        err(EXPECTED_TOKEN, t, "\"" + lexeme + "\"", Token.typeName(t != null ? t.type : Token.UNDEFINED));
        unmarkNode();
        return Token.of(IDENTIFIER, lexeme, t != null ? t.position : Position.UNKNOWN);
    }

    private Identifier expectIdentifier() {
        Token t = stream.peek();
        if (t != null && t.is(IDENTIFIER)) {
            stream.advance();
            return new Identifier(t.lexeme, t.position);
        }
        err(EXPECTED_TOKEN, t, "IDENTIFIER", Token.typeName(t != null ? t.type : Token.UNDEFINED));
        unmarkNode();
        return new Identifier("", t != null ? t.position : Position.UNKNOWN);
    }

    private void semicolon() {
        if (stream.match(SEMICOLON))
            return;
        Token t = stream.peek();
        err(EXPECTED_TOKEN, t, ";", Token.typeName(t != null ? t.type : Token.UNDEFINED));
        unmarkNode();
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

                Decl decl;
                if (stream.check("class")) {
                    ClassDecl cls = classDecl(mods);
                    unit.addClass(cls);
                    decl = cls;
                } else if (stream.check("field")) {
                    FieldDecl field = fieldDecl(mods);
                    unit.addField(field);
                    decl = field;
                } else if (stream.check("method")) {
                    MethodDecl method = methodDecl(mods);
                    unit.addMethod(method);
                    decl = method;
                } else if (stream.check("operator")) {
                    OperatorDecl operator = operatorDecl(mods);
                    unit.addOperator(operator);
                    decl = operator;
                } else {
                    err(EXPECTED_TOKEN, stream.peek(),
                            "class, field, method or operator",
                            Token.typeName(stream.peek().type));
                    synchronizeAfter(DEFAULT_TOPLEVEL_RECOVERY);
                    continue;
                }

                pushNode(decl);
                try {
                    semicolon();
                } finally {
                    popNode();
                }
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

        ClassDecl decl = new ClassDecl(modifiers, name,
                new ArrayList<>(), new ArrayList<>(), new ArrayList<>(),
                new ArrayList<>(), pos(start));
        return pushNode(decl, () -> {
            if (stream.matchSequence(COLON, COLON)) {
                expect(LANGLE);
                decl.typeParameters = stream.check(RANGLE)
                        ? new ArrayList<>()
                        : typeParameterList();
                expect(RANGLE);
            }

            expect(LPAREN);
            decl.parameters = stream.check(RPAREN)
                    ? new ArrayList<>()
                    : parameterList();
            expect(RPAREN);

            if (stream.match(COLON))
                decl.supers = superList();
            else
                decl.supers = new ArrayList<>();

            if (stream.match(LBRACE)) {
                decl.members = memberList();
                expect(RBRACE);
            }

            decl.position = between(start, stream.previous());
            return decl;
        });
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
                pushNode(member);
                try {
                    semicolon();
                } finally {
                    popNode();
                }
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

        FieldDecl decl = new FieldDecl(modifiers, name, null, null, pos(start));
        return pushNode(decl, () -> {
            if (stream.match(COLON))
                decl.type = type();
            if (stream.matchSequence(MINUS, RANGLE))
                decl.value = expr();
            decl.position = between(start, stream.previous());
            return decl;
        });
    }

    private MethodDecl methodDecl(List<Modifier> modifiers) {
        Token start = expect("method");
        Identifier name = expectIdentifier();

        MethodDecl decl = new MethodDecl(modifiers, name, null,
                new ArrayList<>(), new ArrayList<>(), null, pos(start));
        return pushNode(decl, () -> {
            if (stream.matchSequence(COLON, COLON)) {
                expect(LANGLE);
                decl.typeParameters = stream.check(RANGLE)
                        ? new ArrayList<>()
                        : typeParameterList();
                expect(RANGLE);
            }

            expect(LPAREN);
            decl.parameters = stream.check(RPAREN)
                    ? new ArrayList<>()
                    : parameterList();
            expect(RPAREN);

            if (stream.match(COLON))
                decl.type = type();

            if (stream.check(LBRACE))
                decl.body = block();

            decl.position = span(start, decl.body != null ? decl.body : stream.previous());
            return decl;
        });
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
            unmarkNode();
            fixity = Operator.INFIX;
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
            unmarkNode();
            opLexeme = "";
        }

        Operator op = new Operator(opLexeme, pos(start));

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

        OperatorDecl decl = new OperatorDecl(modifiers, fixity, parameters,
                op, type, null, typeParameters, pos(start));

        return pushNode(decl, () -> {
            if (stream.check(LBRACE)) { decl.body = block(); }

            decl.position = span(start, decl.body != null ? decl.body : stream.previous());
            return decl;
        });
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
            unmarkNode();
        }

        ParameterDecl decl = new ParameterDecl(name, null, null, pos(name));
        return pushNode(decl, () -> {
            if (stream.match(COLON))
                decl.type = type();
            if (stream.matchSequence(MINUS, RANGLE))
                decl.init = expr();
            decl.position = decl.init != null ? decl.init.getPosition()
                    : (decl.type != null ? decl.type.getPosition() : pos(name));
            return decl;
        });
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
        TypeParameterDecl decl = new TypeParameterDecl(name, null, pos(name));
        return pushNode(decl, () -> {
            if (stream.match(COLON))
                decl.bounds = boundList();
            Positioned end = (decl.bounds != null && !decl.bounds.isEmpty())
                    ? decl.bounds.get(decl.bounds.size() - 1)
                    : name;
            decl.position = Position.between(name.getPosition(), end.getPosition());
            return decl;
        });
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
            unmarkNode();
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
        BlockStmt blk = new BlockStmt(new ArrayList<>(), pos(start));
        return pushNode(blk, () -> {
            while (!stream.isAtEnd() && !stream.check(RBRACE) && !stream.check(EOF)) {
                try {
                    Stmt s = stmt();
                    if (s != null)
                        blk.statements.add(s);
                } catch (RuntimeException e) {
                    err(PARSER_ERROR, stream.peek(), "parser: " + e.getMessage());
                    synchronizeAfter(DEFAULT_STMT_RECOVERY);
                }
            }
            Token end = expect(RBRACE);
            blk.position = Position.between(start.position, end.position);
            return blk;
        });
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
            BreakStmt s = new BreakStmt(pos(t));
            return pushNode(s, () -> {
                semicolon();
                return s;
            });
        }
        if (stream.match("continue")) {
            Token t = stream.previous();
            ContinueStmt s = new ContinueStmt(pos(t));
            return pushNode(s, () -> {
                semicolon();
                return s;
            });
        }
        if (stream.match("return")) {
            Token t = stream.previous();
            ReturnStmt s = new ReturnStmt(null, pos(t));
            return pushNode(s, () -> {
                if (stream.check(SEMICOLON)) {
                    semicolon();
                } else {
                    s.value = expr();
                    semicolon();
                    s.position = between(t, s.value);
                }
                return s;
            });
        }
        if (stream.check(LBRACE))
            return block();
        return exprStmt();
    }

    private LetStmt letDecl() {
        Token start = expect("let");
        Identifier name = expectIdentifier();
        LetStmt s = new LetStmt(name, null, null, pos(start));
        return pushNode(s, () -> {
            if (stream.match(COLON))
                s.type = type();
            if (stream.matchSequence(MINUS, RANGLE))
                s.value = expr();
            semicolon();
            s.position = Position.between(start.position, stream.previous().position);
            return s;
        });
    }

    private IfStmt ifStmt() {
        Token start = expect("if");
        IfStmt s = new IfStmt(null, null, null, pos(start));
        return pushNode(s, () -> {
            expect(LPAREN);
            s.condition = expr();
            expect(RPAREN);
            s.thenBranch = stmt();
            if (stream.match("else"))
                s.elseBranch = stmt();
            s.position = Position.between(start.position,
                    (s.elseBranch != null ? s.elseBranch : s.thenBranch).getPosition());
            return s;
        });
    }

    private WhileStmt whileStmt() {
        Token start = expect("while");
        WhileStmt s = new WhileStmt(null, null, pos(start));
        return pushNode(s, () -> {
            expect(LPAREN);
            s.condition = expr();
            expect(RPAREN);
            s.body = stmt();
            s.position = Position.between(start.position, s.body.getPosition());
            return s;
        });
    }

    private ExprStmt exprStmt() {
        Token start = stream.peek();
        ExprStmt s = new ExprStmt(null, start != null ? start.position : Position.UNKNOWN);
        return pushNode(s, () -> {
            s.expression = expr();
            s.position = pos(s.expression);
            semicolon();
            return s;
        });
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
            Operator op = new Operator(sb.toString(), pos(t));

            List<Typed> typeArguments = null;
            if (stream.matchSequence(COLON, COLON)) {
                expect(LANGLE);
                typeArguments = stream.check(RANGLE) ? new ArrayList<>() : typeArgumentList();
                expect(RANGLE);
            }

            Token next = stream.peek();
            if (next != null && (next.is(DEFAULT_PRIMARY_TYPE) || next.is(DEFAULT_OPERATOR_TYPE))) {
                Expr right = prefix();
                left = new OperatorExpr(Operator.INFIX, List.of(left, right), op,
                        typeArguments, between(left, right));
            } else {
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
            Operator op = new Operator(sb.toString(), pos(first));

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
                OperatorExpr e = new OperatorExpr(Operator.PREFIX, List.of(operand), op,
                        typeArguments, between(first, operand));
                return pushNode(e, () -> {
                    unmarkNode();
                    return e;
                });
            }
            Expr right = prefix();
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
                MemberExpr me = new MemberExpr(expr, null, pos(t));
                expr = pushNode(me, () -> {
                    Token nameTok = stream.peek();
                    if (nameTok != null && nameTok.is(IDENTIFIER)) {
                        stream.advance();
                        me.name = new Identifier(nameTok.lexeme, nameTok.position);
                    } else {
                        me.name = new Identifier("", nameTok != null ? nameTok.position : Position.UNKNOWN);
                        err(EXPECTED_TOKEN, nameTok, "IDENTIFIER",
                                Token.typeName(nameTok != null ? nameTok.type : Token.UNDEFINED));
                        unmarkNode();
                    }
                    me.position = Position.between(me.object.getPosition(), me.name.getPosition());
                    return me;
                });
                if (!expr.isComplete())
                    return expr;
                continue;
            }

            if (t.is(LPAREN)) {
                stream.advance();
                List<Expr> args = new ArrayList<>();
                if (!stream.check(RPAREN))
                    args = argumentList();
                CallExpr ce = new CallExpr(expr, null, args, pos(expr));
                expr = pushNode(ce, () -> {
                    Token close = expect(RPAREN);
                    ce.position = Position.between(ce.callee.getPosition(), close.position);
                    return ce;
                });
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
                    CallExpr ce = new CallExpr(expr, typeArgs, args, pos(expr));
                    expr = pushNode(ce, () -> {
                        Token close = expect(RPAREN);
                        ce.position = Position.between(ce.callee.getPosition(), close.position);
                        return ce;
                    });
                    continue;
                }
                err(EXPECTED_TOKEN, stream.peek(), "(", "::");
                unmarkNode();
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
            return pushNode(r, () -> {
                unmarkNode();
                return r;
            });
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
            ParenthesizedExpr p = new ParenthesizedExpr(null, pos(t));
            return pushNode(p, () -> {
                p.inner = expr();
                Token close = expect(RPAREN);
                p.position = Position.between(t.position, close.position);
                return p;
            });
        }

        err(UNEXPECTED_TOKEN, t, t.lexeme);
        Identifier ghost = new Identifier("", t.position);
        RefExpr r = new RefExpr(ghost, ghost.getPosition());
        return pushNode(r, () -> {
            unmarkNode();
            return r;
        });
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
