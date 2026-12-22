package com.projectpilot.services.impact;

import java.util.*;

public interface LanguageAnalyzer {
    record Change(String symbol,String change,int line,int endLine,String previousSignature,String signature) {}
    record Difference(String capability,List<Change> changes) {}
    Difference compare(String path,String previous,String current);
}
