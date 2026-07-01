package com.eightfold.transformer.model;

import java.util.List;
import java.util.Map;

public class RawRecord {
    public String sourceType;
    public String sourceName;
    public String fullName;
    public List<String> emails;
    public List<String> phones;
    public String headline;
    public String location;
    public List<String> skills;
    public List<Map<String, String>> experience;
    public List<Map<String, String>> education;
    public String githubUrl;
    public String linkedinUrl;
    public double rawConfidence;
}
