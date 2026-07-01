package com.eightfold.transformer.extraction;

import com.eightfold.transformer.model.RawRecord;

public interface Extractor {
    RawRecord extract(String source);
}