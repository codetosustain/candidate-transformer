package com.eightfold.transformer.projection;

import java.util.List;

/**
 * Maps directly onto the runtime config JSON shape from the assignment brief:
 * {
 *   "fields": [
 *     { "path": "full_name", "type": "string", "required": true },
 *     { "path": "primary_email", "from": "emails[0]", "type": "string", "required": true },
 *     { "path": "phone", "from": "phones[0]", "type": "string", "normalize": "E164" },
 *     { "path": "skills", "from": "skills[].name", "type": "string[]", "normalize": "canonical" }
 *   ],
 *   "include_confidence": true,
 *   "on_missing": "null"
 * }
 */
public class OutputConfig {

    public List<FieldSpec> fields;
    public boolean include_confidence = false;
    public boolean include_provenance = false;
    public String on_missing = "null"; // "null" | "omit" | "error"

    public static class FieldSpec {
        public String path;      // the OUTPUT key name (after any rename)
        public String from;      // the CANONICAL field to read from; defaults to `path` if absent
        public String type;      // "string", "number", "string[]", etc. — used for validation
        public boolean required = false;
        public String normalize; // optional hint, e.g. "E164", "canonical" — mostly informational here
        // since actual normalization already happened during merge

        public String sourceField() {
            return (from != null && !from.isBlank()) ? from : path;
        }
    }
}