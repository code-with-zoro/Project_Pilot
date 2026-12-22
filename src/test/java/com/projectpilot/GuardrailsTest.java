package com.projectpilot;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.projectpilot.validators.*;
import com.projectpilot.exceptions.custom.ApiException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GuardrailsTest {
    @Test void sharedDecisions() throws Exception {
        var mapper=new ObjectMapper();
        var cases=mapper.readTree(getClass().getResourceAsStream("/guardrail-cases.json"));
        var validator=new EventValidator(mapper,"");
        cases.fields().forEachRemaining(group->group.getValue().forEach(item->{
            String value=item.asText(), expected=group.getKey();
            switch(expected) {
                case "safe","unsafe" -> assertEquals(expected.equals("unsafe"),Guardrails.sensitive(value));
                default -> {
                    assertEquals(expected,Guardrails.classify(value).name(),value);
                    if(!expected.equals("ALLOW")) assertThrows(ApiException.class,()->validator.path(value));
                }
            }
        }));
    }
    @Test void nestedEvidence() {
        var validator=new EventValidator(new ObjectMapper(),"");
        for(String field:new String[]{"\"previousFilePath\":\"x/.evn\"","\"diff\":\"-DB_PASSWORD=synthetic\"",
            "\"references\":[{\"filePath\":\"pom.xml\"}]","\"relatedFiles\":[\".ssh/config\"]",
            "\"changedSymbols\":[{\"snippet\":\"patient_id: 12345678\"}]"}) {
            var bytes=("{\"timestamp\":\"2026-12-14T00:00:00Z\","+field+"}").getBytes();
            assertThrows(ApiException.class,()->validator.parse(bytes));
        }
    }
}
