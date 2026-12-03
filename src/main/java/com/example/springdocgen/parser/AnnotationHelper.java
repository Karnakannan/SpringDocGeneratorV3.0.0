package com.example.springdocgen.parser;

import com.github.javaparser.ast.expr.*;
import com.github.javaparser.ast.nodeTypes.NodeWithAnnotations;

import java.util.*;

public final class AnnotationHelper {

    private AnnotationHelper() {}

    public static Optional<AnnotationExpr> getAnnotation(NodeWithAnnotations<?> node, String... simpleNames) {
        Set<String> targets = Set.of(simpleNames);
        return node.getAnnotations().stream()
                .filter(ann -> targets.contains(ann.getName().getIdentifier()))
                .findFirst();
    }

    public static boolean hasAnnotation(NodeWithAnnotations<?> node, String... simpleNames) {
        return getAnnotation(node, simpleNames).isPresent();
    }

    public static Optional<String> getStringAttribute(AnnotationExpr ann, String... keys) {
        if (ann instanceof SingleMemberAnnotationExpr single) {
            if (List.of(keys).contains("value")) {
                return extractFirstString(single.getMemberValue());
            }
        } else if (ann instanceof NormalAnnotationExpr normal) {
            for (String key : keys) {
                for (MemberValuePair pair : normal.getPairs()) {
                    if (pair.getNameAsString().equals(key)) {
                        return extractFirstString(pair.getValue());
                    }
                }
            }
        }
        return Optional.empty();
    }

    public static List<String> getStringListAttribute(AnnotationExpr ann, String... keys) {
        List<String> results = new ArrayList<>();
        if (ann instanceof SingleMemberAnnotationExpr single && List.of(keys).contains("value")) {
            extractAllStrings(single.getMemberValue(), results);
        } else if (ann instanceof NormalAnnotationExpr normal) {
            for (String key : keys) {
                for (MemberValuePair pair : normal.getPairs()) {
                    if (pair.getNameAsString().equals(key)) {
                        extractAllStrings(pair.getValue(), results);
                    }
                }
            }
        }
        return results;
    }

    public static Optional<Boolean> getBooleanAttribute(AnnotationExpr ann, String key) {
        if (ann instanceof NormalAnnotationExpr normal) {
            for (MemberValuePair pair : normal.getPairs()) {
                if (pair.getNameAsString().equals(key) && pair.getValue() instanceof BooleanLiteralExpr boolExpr) {
                    return Optional.of(boolExpr.getValue());
                }
            }
        }
        return Optional.empty();
    }

    public static Optional<Long> getLongAttribute(AnnotationExpr ann, String... keys) {
        if (ann instanceof SingleMemberAnnotationExpr single && List.of(keys).contains("value")) {
            return parseLong(single.getMemberValue());
        } else if (ann instanceof NormalAnnotationExpr normal) {
            for (String key : keys) {
                for (MemberValuePair pair : normal.getPairs()) {
                    if (pair.getNameAsString().equals(key)) {
                        return parseLong(pair.getValue());
                    }
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<Long> parseLong(Expression expr) {
        if (expr instanceof IntegerLiteralExpr i) return Optional.of(i.asNumber().longValue());
        if (expr instanceof LongLiteralExpr l) return Optional.of(l.asNumber().longValue());
        if (expr instanceof UnaryExpr u && u.getOperator() == UnaryExpr.Operator.MINUS) {
            return parseLong(u.getExpression()).map(v -> -v);
        }
        return Optional.empty();
    }

    private static Optional<String> extractFirstString(Expression expr) {
        List<String> list = new ArrayList<>();
        extractAllStrings(expr, list);
        return list.isEmpty() ? Optional.empty() : Optional.of(list.get(0));
    }

    private static void extractAllStrings(Expression expr, List<String> out) {
        if (expr instanceof StringLiteralExpr str) {
            out.add(str.getValue());
        } else if (expr instanceof ArrayInitializerExpr arr) {
            for (Expression element : arr.getValues()) {
                extractAllStrings(element, out);
            }
        } else if (expr instanceof FieldAccessExpr fa) {
            out.add(resolveCommonConstant(fa.toString()));
        } else if (expr instanceof NameExpr ne) {
            out.add(resolveCommonConstant(ne.getNameAsString()));
        }
    }

    private static String resolveCommonConstant(String exprStr) {
        return switch (exprStr) {
            case "MediaType.APPLICATION_JSON_VALUE", "APPLICATION_JSON_VALUE" -> "application/json";
            case "MediaType.APPLICATION_XML_VALUE", "APPLICATION_XML_VALUE" -> "application/xml";
            case "MediaType.MULTIPART_FORM_DATA_VALUE", "MULTIPART_FORM_DATA_VALUE" -> "multipart/form-data";
            case "MediaType.TEXT_PLAIN_VALUE", "TEXT_PLAIN_VALUE" -> "text/plain";
            default -> exprStr.contains(".") ? exprStr.substring(exprStr.lastIndexOf('.') + 1) : exprStr;
        };
    }

    public static String cleanJavadoc(Optional<String> rawComment) {
        if (rawComment.isEmpty()) return "";
        String text = rawComment.get()
                .replaceAll("(?m)^\\s*\\* ?", "")
                .replaceAll("@param.*", "")
                .replaceAll("@return.*", "")
                .replaceAll("@throws.*", "")
                .trim();
        return text.replaceAll("\\s+", " ");
    }
}
