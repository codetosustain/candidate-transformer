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
import java.util.List;
import java.util.Map;

public class App {
    public static void main(String[] args) throws Exception {

        Normalizer normalizer = new Normalizer();

        RawRecord csvRecord = new CsvExtractor().extract("src/main/resources/recruiter.csv");
        RawRecord githubRecord = new GitHubExtractor().extract("torvalds");
        RawRecord linkedinRecord = new LinkedInExtractor().extract("src/main/resources/linkedin_sample.json");
        linkedinRecord.emails = csvRecord.emails;

        List<RawRecord> allRecords = List.of(csvRecord, githubRecord, linkedinRecord);

        CandidateMerger merger = new CandidateMerger(normalizer);
        List<CanonicalProfile> profiles = merger.mergeAll(allRecords);

        ObjectMapper mapper = new ObjectMapper();

        System.out.println("=== DEFAULT SCHEMA ===");
        System.out.println(mapper.writerWithDefaultPrettyPrinter()
                .writeValueAsString(profiles.get(0)));

        System.out.println("\n=== CUSTOM CONFIG + VALIDATION ===");
        OutputConfig config = mapper.readValue(
                new File("src/main/resources/config.json"), OutputConfig.class);

        OutputProjector projector = new OutputProjector();
        List<Map<String, Object>> projected = projector.projectAll(profiles, config);

        SchemaValidator validator = new SchemaValidator();
        List<SchemaValidator.ValidationResult> validationResults =
                validator.validateAll(projected, config);

        for (int i = 0; i < projected.size(); i++) {
            System.out.println("\n--- Candidate " + (i + 1) + " ---");
            System.out.println(mapper.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(projected.get(i)));
            SchemaValidator.ValidationResult vr = validationResults.get(i);
            System.out.println("Valid: " + vr.valid());
            if (!vr.errors().isEmpty()) System.out.println("Errors: " + vr.errors());
        }

        System.out.println("\n=== on_missing=omit ===");
        config.on_missing = "omit";
        List<Map<String, Object>> omitted = projector.projectAll(profiles, config);
        System.out.println(mapper.writerWithDefaultPrettyPrinter()
                .writeValueAsString(omitted.get(0)));

        normalizer.closeSkillNormalizer();
    }
}