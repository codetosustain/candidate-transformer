package com.eightfold.transformer.validation;

import com.eightfold.transformer.projection.OutputConfig;

import java.util.*;

/**
 * Validates a projected output map against the requested OutputConfig schema.
 *
 * DESIGN: validation happens AFTER projection, on the plain Map<String,Object>
 * that's about to be returned — not on the CanonicalProfile itself. This keeps
 * the two concerns cleanly separated: the profile is always fully populated
 * internally; only the output view is validated against the requested shape.
 *
 * VALIDATION RULES:
 * - Required fields must be present and non-null in the output map
 * - Type checking: "string", "number", "boolean", "string[]", "number[]", "object"
 * - Unknown types are logged but not rejected (forward-compatibility)
 * - A validation failure produces a ValidationResult with errors listed —
 *   it never throws, so callers decide whether to reject or warn-and-pass
 */
public class SchemaValidator {

    public ValidationResult validate(Map<String, Object> output, OutputConfig config) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        if (config == null || config.fields == null) {
            return new ValidationResult(true, errors, warnings);
        }

        for (OutputConfig.FieldSpec spec : config.fields) {
            Object value = output.get(spec.path);

            // ---- required check ----
            if (spec.required && value == null) {
                errors.add("Required field '" + spec.path + "' is null or missing in output");
                continue;
            }

            if (value == null) continue; // null non-required field — skip type check

            // ---- type check ----
            if (spec.type != null) {
                String typeError = checkType(spec.path, value, spec.type);
                if (typeError != null) {
                    errors.add(typeError);
                }
            }
        }

        // ---- confidence bounds check ----
        Object confidence = output.get("overall_confidence");
        if (confidence instanceof Number n) {
            double d = n.doubleValue();
            if (d < 0.0 || d > 1.0) {
                errors.add("overall_confidence out of bounds: " + d + " (must be 0.0 to 1.0)");
            }
        }

        return new ValidationResult(errors.isEmpty(), errors, warnings);
    }

    public List<ValidationResult> validateAll(List<Map<String, Object>> outputs, OutputConfig config) {
        List<ValidationResult> results = new ArrayList<>();
        for (int i = 0; i < outputs.size(); i++) {
            ValidationResult result = validate(outputs.get(i), config);
            if (!result.valid()) {
                System.err.println("Validation failed for output[" + i + "]: " + result.errors());
            }
            results.add(result);
        }
        return results;
    }

    private String checkType(String fieldPath, Object value, String expectedType) {
        return switch (expectedType.toLowerCase()) {
            case "string" -> (value instanceof String) ? null
                    : "Field '" + fieldPath + "' expected string, got "
                      + value.getClass().getSimpleName();

            case "number" -> (value instanceof Number) ? null
                    : "Field '" + fieldPath + "' expected number, got "
                      + value.getClass().getSimpleName();

            case "boolean" -> (value instanceof Boolean) ? null
                    : "Field '" + fieldPath + "' expected boolean, got "
                      + value.getClass().getSimpleName();

            case "object" ->
                // Valid type — no further type-checking needed.
                // Structure is validated by the projection layer itself.
                    null;

            case "string[]" -> {
                if (!(value instanceof List<?> list)) {
                    yield "Field '" + fieldPath + "' expected string[], got "
                            + value.getClass().getSimpleName();
                }
                for (Object item : list) {
                    if (!(item instanceof String)) {
                        yield "Field '" + fieldPath
                                + "' expected string[] but contains non-string: " + item;
                    }
                }
                yield null;
            }

            case "number[]" -> {
                if (!(value instanceof List<?> list)) {
                    yield "Field '" + fieldPath + "' expected number[], got "
                            + value.getClass().getSimpleName();
                }
                for (Object item : list) {
                    if (!(item instanceof Number)) {
                        yield "Field '" + fieldPath
                                + "' expected number[] but contains non-number: " + item;
                    }
                }
                yield null;
            }

            case "object[]" -> {
                if (!(value instanceof List<?> list)) {
                    yield "Field '" + fieldPath + "' expected object[], got "
                            + value.getClass().getSimpleName();
                }
                for (Object item : list) {
                    if (!(item instanceof Map)) {
                        yield "Field '" + fieldPath
                                + "' expected object[] but contains non-object: " + item;
                    }
                }
                yield null;
            }

            default -> {
                // Unknown type — log once but don't fail validation.
                // This keeps the validator forward-compatible with new types
                // added to configs before the validator is updated to know them.
                System.err.println("Unknown type '" + expectedType + "' for field '"
                        + fieldPath + "' — skipping type check (forward-compatible)");
                yield null;
            }
        };
    }

    public record ValidationResult(boolean valid, List<String> errors, List<String> warnings) {}
}