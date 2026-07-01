package com.eightfold.transformer;

import com.eightfold.transformer.extraction.CsvExtractor;
import com.eightfold.transformer.extraction.GitHubExtractor;
import com.eightfold.transformer.extraction.LinkedInExtractor;
import com.eightfold.transformer.merging.CandidateMerger;
import com.eightfold.transformer.model.CanonicalProfile;
import com.eightfold.transformer.model.RawRecord;
import com.eightfold.transformer.normalization.Normalizer;
import com.eightfold.transformer.projection.OutputConfig;
import com.eightfold.transformer.projection.OutputProjector;
import com.eightfold.transformer.validation.SchemaValidator;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * CLI entry point.
 *
 * USAGE:
 *   java -jar candidate-transformer.jar [options]
 *
 * OPTIONS:
 *   --csv <path>          Path to recruiter CSV file
 *   --github <username>   GitHub username to fetch
 *   --linkedin <path>     Path to LinkedIn JSON file
 *   --config <path>       Path to output config JSON (optional — uses default schema if absent)
 *   --output <path>       Output file path (optional — prints to stdout if absent)
 *
 * EXAMPLES:
 *   java -jar candidate-transformer.jar --csv recruiter.csv --github torvalds --config config.json
 *   java -jar candidate-transformer.jar --csv recruiter.csv --linkedin linkedin.json --output out.json
 */
public class Main {

    public static void main(String[] args) throws Exception {
        // ---- parse args ----
        String csvPath = null;
        String githubUsername = null;
        String linkedinPath = null;
        String configPath = null;
        String outputPath = null;

        for (int i = 0; i < args.length - 1; i++) {
            switch (args[i]) {
                case "--csv"      -> csvPath = args[++i];
                case "--github"   -> githubUsername = args[++i];
                case "--linkedin" -> linkedinPath = args[++i];
                case "--config"   -> configPath = args[++i];
                case "--output"   -> outputPath = args[++i];
            }
        }

        // ---- validate: at least one structured and one unstructured source ----
        boolean hasStructured = (csvPath != null);
        boolean hasUnstructured = (githubUsername != null || linkedinPath != null);

        if (!hasStructured && !hasUnstructured) {
            System.err.println("ERROR: No input sources provided.");
            printUsage();
            System.exit(1);
        }
        if (!hasStructured) {
            System.err.println("WARNING: No structured source provided (--csv). " +
                    "Results may have lower confidence.");
        }
        if (!hasUnstructured) {
            System.err.println("WARNING: No unstructured source provided (--github or --linkedin). " +
                    "Results may lack skills/experience detail.");
        }

        // ---- extract ----
        List<RawRecord> allRecords = new ArrayList<>();
        Normalizer normalizer = new Normalizer();

        if (csvPath != null) {
            System.err.println("[INFO] Extracting from CSV: " + csvPath);
            try {
                RawRecord r = new CsvExtractor().extract(csvPath);
                allRecords.add(r);
            } catch (Exception e) {
                System.err.println("[WARN] CSV extraction failed, skipping: " + e.getMessage());
            }
        }

        if (githubUsername != null) {
            System.err.println("[INFO] Extracting from GitHub: " + githubUsername);
            try {
                RawRecord r = new GitHubExtractor().extract(githubUsername);
                allRecords.add(r);
            } catch (Exception e) {
                System.err.println("[WARN] GitHub extraction failed, skipping: " + e.getMessage());
            }
        }

        if (linkedinPath != null) {
            System.err.println("[INFO] Extracting from LinkedIn: " + linkedinPath);
            try {
                RawRecord r = new LinkedInExtractor().extract(linkedinPath);
                allRecords.add(r);
            } catch (Exception e) {
                System.err.println("[WARN] LinkedIn extraction failed, skipping: " + e.getMessage());
            }
        }

        if (allRecords.isEmpty()) {
            System.err.println("ERROR: All sources failed to extract. Nothing to merge.");
            System.exit(1);
        }

        // ---- merge ----
        System.err.println("[INFO] Merging " + allRecords.size() + " source records...");
        CandidateMerger merger = new CandidateMerger(normalizer);
        List<CanonicalProfile> profiles = merger.mergeAll(allRecords);
        System.err.println("[INFO] Detected " + profiles.size() + " distinct candidate(s)");

        // ---- project ----
        ObjectMapper mapper = new ObjectMapper();
        List<Map<String, Object>> output;

        if (configPath != null) {
            System.err.println("[INFO] Applying output config: " + configPath);
            OutputConfig config = mapper.readValue(new File(configPath), OutputConfig.class);
            OutputProjector projector = new OutputProjector();
            output = projector.projectAll(profiles, config);

            // ---- validate ----
            System.err.println("[INFO] Validating output against schema...");
            SchemaValidator validator = new SchemaValidator();
            List<SchemaValidator.ValidationResult> results = validator.validateAll(output, config);
            long failCount = results.stream().filter(r -> !r.valid()).count();
            if (failCount > 0) {
                System.err.println("[WARN] " + failCount + " candidate(s) failed schema validation " +
                        "— included in output with errors noted above");
            } else {
                System.err.println("[INFO] All outputs passed schema validation");
            }
        } else {
            // Default: serialize full CanonicalProfiles directly
            System.err.println("[INFO] No config provided — emitting default schema");
            output = new ArrayList<>();
            for (CanonicalProfile profile : profiles) {
                @SuppressWarnings("unchecked")
                Map<String, Object> map = mapper.convertValue(profile, Map.class);
                output.add(map);
            }
        }

        // ---- emit ----
        String json = mapper.writerWithDefaultPrettyPrinter()
                .writeValueAsString(output.size() == 1 ? output.get(0) : output);

        if (outputPath != null) {
            Files.writeString(Paths.get(outputPath), json);
            System.err.println("[INFO] Output written to: " + outputPath);
        } else {
            System.out.println(json);
        }

        normalizer.closeSkillNormalizer();
        System.err.println("[INFO] Done.");
    }

    private static void printUsage() {
        System.err.println("""
            USAGE:
              java -jar candidate-transformer.jar [options]
            
            OPTIONS:
              --csv <path>          Path to recruiter CSV file
              --github <username>   GitHub username to fetch
              --linkedin <path>     Path to LinkedIn JSON file
              --config <path>       Path to output config JSON (optional)
              --output <path>       Output file path (optional, defaults to stdout)
            
            EXAMPLES:
              java -jar candidate-transformer.jar --csv recruiter.csv --github torvalds
              java -jar candidate-transformer.jar --csv r.csv --linkedin li.json --config cfg.json --output out.json
            """);
    }
}