package com.example.springdocgen.parser;

import com.example.springdocgen.model.DtoFieldMetadata;
import com.example.springdocgen.model.DtoMetadata;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.*;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.type.TypeParameter;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class DtoRegistry {

    private static final Set<String> VALIDATION_ANNOTATIONS = Set.of(
            "NotNull", "NotBlank", "NotEmpty", "Size", "Pattern",
            "Min", "Max", "Email", "Positive", "PositiveOrZero",
            "Negative", "NegativeOrZero", "Past", "Future", "Digits", "Valid"
    );

    private final Map<String, DtoMetadata> dtosBySimpleName = new ConcurrentHashMap<>();

    public void indexCompilationUnit(CompilationUnit cu) {
        String pkg = cu.getPackageDeclaration().map(p -> p.getNameAsString()).orElse("");

        cu.findAll(ClassOrInterfaceDeclaration.class).forEach(cls -> {
            if (!cls.isInterface()) {
                DtoMetadata meta = extractFromClass(cls, pkg);
                dtosBySimpleName.put(cls.getNameAsString(), meta);
            }
        });

        cu.findAll(RecordDeclaration.class).forEach(rec -> {
            DtoMetadata meta = extractFromRecord(rec, pkg);
            dtosBySimpleName.put(rec.getNameAsString(), meta);
        });

        cu.findAll(EnumDeclaration.class).forEach(enm -> {
            List<String> values = enm.getEntries().stream()
                    .map(EnumConstantDeclaration::getNameAsString)
                    .toList();
            String desc = AnnotationHelper.cleanJavadoc(enm.getComment().map(c -> c.getContent()));
            dtosBySimpleName.put(enm.getNameAsString(), new DtoMetadata(
                    enm.getNameAsString(), pkg, desc, List.of(), List.of(), true, values
            ));
        });
    }

    private DtoMetadata extractFromClass(ClassOrInterfaceDeclaration cls, String pkg) {
        List<String> typeParams = cls.getTypeParameters().stream()
                .map(TypeParameter::getNameAsString)
                .toList();

        List<DtoFieldMetadata> fields = new ArrayList<>();
        for (FieldDeclaration field : cls.getFields()) {
            if (field.isStatic()) continue;
            for (VariableDeclarator var : field.getVariables()) {
                fields.add(buildFieldMetadata(
                        var.getNameAsString(),
                        var.getTypeAsString(),
                        field,
                        field.getComment().map(c -> c.getContent())
                ));
            }
        }

        String desc = AnnotationHelper.getAnnotation(cls, "Schema")
                .flatMap(ann -> AnnotationHelper.getStringAttribute(ann, "description"))
                .orElse(AnnotationHelper.cleanJavadoc(cls.getComment().map(c -> c.getContent())));

        return new DtoMetadata(cls.getNameAsString(), pkg, desc, typeParams, fields, false, List.of());
    }

    private DtoMetadata extractFromRecord(RecordDeclaration rec, String pkg) {
        List<String> typeParams = rec.getTypeParameters().stream()
                .map(TypeParameter::getNameAsString)
                .toList();

        List<DtoFieldMetadata> fields = new ArrayList<>();
        for (Parameter param : rec.getParameters()) {
            fields.add(buildFieldMetadata(
                    param.getNameAsString(),
                    param.getTypeAsString(),
                    param,
                    Optional.empty()
            ));
        }

        String desc = AnnotationHelper.getAnnotation(rec, "Schema")
                .flatMap(ann -> AnnotationHelper.getStringAttribute(ann, "description"))
                .orElse(AnnotationHelper.cleanJavadoc(rec.getComment().map(c -> c.getContent())));

        return new DtoMetadata(rec.getNameAsString(), pkg, desc, typeParams, fields, false, List.of());
    }

    private DtoFieldMetadata buildFieldMetadata(
            String name,
            String type,
            com.github.javaparser.ast.nodeTypes.NodeWithAnnotations<?> node,
            Optional<String> javadoc
    ) {
        List<String> validations = new ArrayList<>();
        boolean required = false;
        Integer minLen = null;
        Integer maxLen = null;
        String pattern = null;
        Long minimum = null;
        Long maximum = null;

        for (AnnotationExpr ann : node.getAnnotations()) {
            String annName = ann.getName().getIdentifier();
            if (VALIDATION_ANNOTATIONS.contains(annName)) {
                validations.add(annName);
                if (Set.of("NotNull", "NotBlank", "NotEmpty").contains(annName)) {
                    required = true;
                }
                if ("Size".equals(annName)) {
                    minLen = AnnotationHelper.getLongAttribute(ann, "min").map(Long::intValue).orElse(null);
                    maxLen = AnnotationHelper.getLongAttribute(ann, "max").map(Long::intValue).orElse(null);
                }
                if ("Pattern".equals(annName)) {
                    pattern = AnnotationHelper.getStringAttribute(ann, "regexp").orElse(null);
                }
                if ("Min".equals(annName)) {
                    minimum = AnnotationHelper.getLongAttribute(ann, "value").orElse(null);
                }
                if ("Max".equals(annName)) {
                    maximum = AnnotationHelper.getLongAttribute(ann, "value").orElse(null);
                }
            }
        }

        String description = AnnotationHelper.cleanJavadoc(javadoc);
        String example = null;

        Optional<AnnotationExpr> schemaAnn = AnnotationHelper.getAnnotation(node, "Schema");
        if (schemaAnn.isPresent()) {
            description = AnnotationHelper.getStringAttribute(schemaAnn.get(), "description").orElse(description);
            example = AnnotationHelper.getStringAttribute(schemaAnn.get(), "example").orElse(null);
            if (AnnotationHelper.getBooleanAttribute(schemaAnn.get(), "required").orElse(false)) {
                required = true;
            }
        }

        return new DtoFieldMetadata(
                name, type, required, validations, description, example,
                minLen, maxLen, pattern, minimum, maximum
        );
    }

    public Map<String, DtoMetadata> getAllDtos() {
        return Collections.unmodifiableMap(dtosBySimpleName);
    }
}
