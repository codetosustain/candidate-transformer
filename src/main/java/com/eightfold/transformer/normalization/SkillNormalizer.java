package com.eightfold.transformer.normalization;

import ai.djl.huggingface.translator.TextEmbeddingTranslatorFactory;
import ai.djl.inference.Predictor;
import ai.djl.repository.zoo.Criteria;
import ai.djl.repository.zoo.ZooModel;
import ai.djl.translate.TranslateException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;

import java.io.InputStream;
import java.util.*;

public class SkillNormalizer {

    private static final double SIMILARITY_THRESHOLD = 0.75;

    private static final Map<String, String> FAST_PATH = new HashMap<>();
    static {
        FAST_PATH.put("js", "JavaScript");
        FAST_PATH.put("ts", "TypeScript");
        FAST_PATH.put("py", "Python");
        FAST_PATH.put("k8s", "Kubernetes");
        FAST_PATH.put("tf", "Terraform");
        FAST_PATH.put("pg", "PostgreSQL");
        FAST_PATH.put("postgres", "PostgreSQL");
    }

    private final List<String> canonicalNames = new ArrayList<>();
    private final List<float[]> canonicalEmbeddings = new ArrayList<>();
    private ZooModel<String, float[]> model;
    private Predictor<String, float[]> predictor;

    public SkillNormalizer() throws Exception {
        loadCanonicalEmbeddings();
        loadModel();
    }

    private void loadCanonicalEmbeddings() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        InputStream is = getClass().getClassLoader().getResourceAsStream("skill_embeddings.json");
        if (is == null) {
            throw new IllegalStateException("skill_embeddings.json missing from resources folder");
        }
        List<Map<String, Object>> entries = mapper.readValue(is, new TypeReference<>() {});
        for (Map<String, Object> entry : entries) {
            canonicalNames.add((String) entry.get("skill"));
            List<Double> rawEmb = (List<Double>) entry.get("embedding");
            float[] emb = new float[rawEmb.size()];
            for (int i = 0; i < rawEmb.size(); i++) emb[i] = rawEmb.get(i).floatValue();
            canonicalEmbeddings.add(emb);
        }
    }

    private void loadModel() throws Exception {
        Criteria<String, float[]> criteria = Criteria.builder()
                .setTypes(String.class, float[].class)
                .optModelUrls("djl://ai.djl.huggingface.pytorch/sentence-transformers/all-MiniLM-L6-v2")
                .optEngine("PyTorch")
                .optTranslatorFactory(new TextEmbeddingTranslatorFactory())
                .build();
        model = criteria.loadModel();
        predictor = model.newPredictor();
    }

    public String normalizeSkill(String rawSkill) throws TranslateException {
        if (rawSkill == null || rawSkill.isBlank()) return null;
        String trimmed = rawSkill.trim();
        String lower = trimmed.toLowerCase();

        if (FAST_PATH.containsKey(lower)) {
            return FAST_PATH.get(lower);
        }

        float[] rawEmbedding = predictor.predict(trimmed);

        String bestMatch = null;
        double bestScore = -1.0;
        for (int i = 0; i < canonicalEmbeddings.size(); i++) {
            double score = cosineSimilarity(rawEmbedding, canonicalEmbeddings.get(i));
            if (score > bestScore) {
                bestScore = score;
                bestMatch = canonicalNames.get(i);
            }
        }

        return (bestScore >= SIMILARITY_THRESHOLD) ? bestMatch : trimmed;
    }

    public List<String> normalizeSkills(List<String> rawSkills) throws TranslateException {
        List<String> result = new ArrayList<>();
        if (rawSkills == null) return result;
        Set<String> seen = new LinkedHashSet<>();
        for (String skill : rawSkills) {
            String normalized = normalizeSkill(skill);
            if (normalized != null && seen.add(normalized)) {
                result.add(normalized);
            }
        }
        return result;
    }

    private double cosineSimilarity(float[] a, float[] b) {
        double dot = 0, normA = 0, normB = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    public void close() {
        if (predictor != null) predictor.close();
        if (model != null) model.close();
    }
}