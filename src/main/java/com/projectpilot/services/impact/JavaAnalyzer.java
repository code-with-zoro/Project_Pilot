package com.projectpilot.services.impact;

import com.github.javaparser.*;
import com.github.javaparser.ast.body.*;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public class JavaAnalyzer implements LanguageAnalyzer {
    private record Method(String declaration,String body,int line,int end) {}

    private Map<String,Method> parse(String source) {
        var result=new TreeMap<String,Method>();
        if(source==null || source.isBlank()) return result;
        if(source.length()>250000) throw new IllegalArgumentException();
        var parsed=new JavaParser(new ParserConfiguration().setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21))
            .parse(source);
        if(!parsed.isSuccessful()) throw new IllegalArgumentException();
        var unit=parsed.getResult().orElseThrow();
        for(CallableDeclaration<?> method:unit.findAll(CallableDeclaration.class)) {
            TypeDeclaration<?> parent=method.findAncestor(TypeDeclaration.class).orElseThrow();
            String type=parent.getFullyQualifiedName().orElse(parent.getNameAsString());
            String id=type+"."+method.getSignature().asString();
            String declaration=method.getDeclarationAsString(true,true,false);
            if(result.put(id,new Method(declaration,method.toString(),method.getBegin().orElseThrow().line,
                method.getEnd().orElseThrow().line))!=null) throw new IllegalArgumentException();
        }
        return result;
    }

    @Override public Difference compare(String path,String previous,String current) {
        if(!path.endsWith(".java")) return new Difference("EXTENSION_ONLY",List.of());
        try {
            var before=parse(previous);
            var after=parse(current);
            Set<String> keys=new TreeSet<>(before.keySet());
            keys.addAll(after.keySet());
            List<Change> changes=new ArrayList<>();
            for(String id:keys) {
                var a=before.get(id);
                var b=after.get(id);
                if(a!=null && b!=null && a.body.equals(b.body)) continue;
                var source=b==null?a:b;
                changes.add(new Change(id,a==null?"ADDED":b==null?"REMOVED":"MODIFIED",
                    source.line,source.end,a==null?null:a.declaration,b==null?null:b.declaration));
            }
            return new Difference("JAVA_SYNTAX_ONLY",changes);
        } catch(RuntimeException | StackOverflowError ex) {
            return new Difference("JAVA_PARSE_INCOMPLETE",List.of());
        }
    }
}
