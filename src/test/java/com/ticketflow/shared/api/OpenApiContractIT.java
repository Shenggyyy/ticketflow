package com.ticketflow.shared.api;

import com.ticketflow.support.DatabaseIntegrationTest;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.*;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties="ticketflow.payment.simulator-enabled=true")
class OpenApiContractIT extends DatabaseIntegrationTest {
    @Autowired @org.springframework.beans.factory.annotation.Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping routes;
    @Autowired ObjectMapper json;
    @Test void documentedMethodsPathsAndLocalReferencesMatchImplementedApi() throws Exception {
        var document=json.readTree(Files.readString(Path.of("docs/openapi.json")));
        assertThat(document.get("openapi").asString()).isEqualTo("3.1.1");
        Set<String> actual=new TreeSet<>(),documented=new TreeSet<>();
        routes.getHandlerMethods().forEach((mapping,method)->{
            if(!method.getBeanType().getPackageName().endsWith(".api")) return;
            for(String path:mapping.getPatternValues()) if(path.startsWith("/api/v1/"))
                for(var verb:mapping.getMethodsCondition().getMethods()) actual.add(verb.name()+" "+path);
        });
        for(var path:document.get("paths").properties()) {
            for(var operation:path.getValue().properties()) {
                if(!Set.of("get","post","delete","put","patch").contains(operation.getKey())) continue;
                documented.add(operation.getKey().toUpperCase(Locale.ROOT)+" "+path.getKey());
                assertThat(operation.getValue().get("operationId").asString()).isNotBlank();
                assertThat(operation.getValue().get("responses").get("429")).isNotNull();
                if(path.getKey().contains("/admin/")) assertThat(operation.getValue().get("description").asString()).contains("ADMIN");
            }
        }
        assertThat(documented).containsExactlyInAnyOrderElementsOf(actual);
        assertThat(documented).hasSize(37);
        validateReferences(document,document);
        assertThat(document.at("/components/schemas/Id/type").asString()).isEqualTo("string");
        assertThat(document.at("/components/schemas/Minor/type").asString()).isEqualTo("string");
        assertThat(document.at("/components/schemas/HoldInput/properties/seatIds/maxItems").asInt()).isEqualTo(4);
    }
    void validateReferences(JsonNode node,JsonNode root) {
        if(node.isObject()) {
            if(node.has("$ref")) {
                String reference=node.get("$ref").asString(); assertThat(reference).startsWith("#/");
                assertThat(root.at(reference.substring(1)).isMissingNode()).isFalse();
            }
            for(var value:node.properties()) validateReferences(value.getValue(),root);
        } else if(node.isArray()) for(var value:node) validateReferences(value,root);
    }
}
