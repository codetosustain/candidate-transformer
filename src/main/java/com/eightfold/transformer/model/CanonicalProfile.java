package com.eightfold.transformer.model;

import java.util.List;
import java.util.Map;

public class CanonicalProfile {
    public String candidateId;
    public String fullName;
    public List<String> emails;
    public List<String> phones;
    public Map<String, String> location;
    public Map<String, String> links;
    public String headline;
    public Double yearsExperience;
    public List<Map<String, Object>> skills;
    public List<Map<String, String>> experience;
    public List<Map<String, String>> education;
    public List<Map<String, String>> provenance;
    public double overallConfidence;
}