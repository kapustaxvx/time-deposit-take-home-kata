package org.ikigaidigital.adapter.in.rest;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Checks the hand-written contract itself; the generated code is checked in {@link GeneratedApiTest}. */
@SuppressWarnings("unchecked") // YAML is read as untyped maps and lists
class OpenApiContractTest {

    private static final Set<String> HTTP_METHODS = Set.of("get", "put", "post", "delete", "options", "head", "patch", "trace");

    private final Map<String, Object> contract = load("static/openapi.yaml");

    @Test
    void containsExactlyTheTwoRequiredOperations() {
        Set<String> operations = new HashSet<>();
        map(contract, "paths").forEach((path, item) -> ((Map<String, Object>) item).keySet().stream()
                .filter(HTTP_METHODS::contains)
                .forEach(method -> operations.add(method + " " + path)));

        assertThat(operations).containsExactlyInAnyOrder("get /time-deposits", "post /time-deposits/balance-updates");
    }

    @Test
    void listingParametersLeaveTheDefaultPageSizeToTheServer() {
        Map<String, Object> afterId = parameter("afterId");
        Map<String, Object> limit = parameter("limit");

        assertThat(map(afterId, "schema")).containsEntry("default", 0);
        // A default here would be filled in by the generated code and make the configured default dead.
        assertThat(map(limit, "schema")).doesNotContainKey("default").containsEntry("minimum", 1);
        assertThat(afterId).containsEntry("required", false);
        assertThat(limit).containsEntry("required", false);
    }

    @Test
    void documentedMaximumLimitMatchesConfiguredMaximumPageSize() {
        Map<String, Object> listing = map(map(load("application.yml"), "time-deposit"), "listing");

        assertThat(map(parameter("limit"), "schema").get("maximum")).isEqualTo(listing.get("max-page-size"));
    }

    @Test
    void responsesAreTheDocumentedOnes() {
        Map<String, Object> update = operation("/time-deposits/balance-updates", "post");

        assertThat(map(operation("/time-deposits", "get"), "responses")).containsOnlyKeys("200", "400");
        // Repeated, overlapping and resumed runs all succeed the same way (no 409).
        assertThat(map(update, "responses")).containsOnlyKeys("204");
        assertThat(update).doesNotContainKey("requestBody");
    }

    @Test
    void timeDepositHasTheReadmeFieldsAllRequired() {
        Map<String, Object> schema = schema("TimeDeposit");

        assertThat(map(schema, "properties")).containsOnlyKeys("id", "planType", "balance", "days", "withdrawals");
        assertThat((List<String>) schema.get("required"))
                .containsExactlyInAnyOrder("id", "planType", "balance", "days", "withdrawals");
        // An unknown plan type is valid data and earns no interest, so it must not be rejected as an enum.
        assertThat(map(map(schema, "properties"), "planType")).doesNotContainKey("enum");
    }

    @Test
    void withdrawalHasIdAmountAndDateAllRequired() {
        Map<String, Object> schema = schema("Withdrawal");

        assertThat(map(schema, "properties")).containsOnlyKeys("id", "amount", "date");
        assertThat((List<String>) schema.get("required")).containsExactlyInAnyOrder("id", "amount", "date");
        assertThat(map(map(schema, "properties"), "date")).containsEntry("format", "date");
    }

    private Map<String, Object> operation(String path, String method) {
        return map(map(map(contract, "paths"), path), method);
    }

    private Map<String, Object> parameter(String name) {
        return ((List<Map<String, Object>>) operation("/time-deposits", "get").get("parameters")).stream()
                .filter(parameter -> name.equals(parameter.get("name")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no parameter " + name));
    }

    private Map<String, Object> schema(String name) {
        return map(map(map(contract, "components"), "schemas"), name);
    }

    private static Map<String, Object> map(Map<String, Object> parent, String key) {
        Object value = parent.get(key);
        assertThat(value).as(key).isInstanceOf(Map.class);
        return (Map<String, Object>) value;
    }

    private static Map<String, Object> load(String resource) {
        try (InputStream in = OpenApiContractTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as(resource).isNotNull();
            return new Yaml().load(in);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
