package org.ikigaidigital.adapter.in.rest;

import org.ikigaidigital.adapter.in.rest.api.TimeDepositsApi;
import org.ikigaidigital.adapter.in.rest.model.TimeDepositDto;
import org.ikigaidigital.adapter.in.rest.model.WithdrawalDto;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** The build generates the REST interface and DTOs from openapi.yaml; this class compiles only if it did. */
class GeneratedApiTest {

    @Test
    void generatedInterfaceHasOneMethodPerContractOperation() throws NoSuchMethodException {
        Map<String, String> mappings = Arrays.stream(TimeDepositsApi.class.getMethods())
                .filter(method -> Modifier.isAbstract(method.getModifiers()))
                .collect(Collectors.toMap(Method::getName, GeneratedApiTest::mapping));

        assertThat(mappings).containsOnly(
                Map.entry("getTimeDeposits", "GET /time-deposits"),
                Map.entry("updateAllBalances", "POST /time-deposits/balance-updates"));

        Method list = TimeDepositsApi.class.getMethod("getTimeDeposits", Integer.class, Integer.class);
        assertThat(list.getGenericReturnType().getTypeName())
                .isEqualTo("org.springframework.http.ResponseEntity<java.util.List<" + TimeDepositDto.class.getName() + ">>");
        assertThat(TimeDepositsApi.class.getMethod("updateAllBalances").getGenericReturnType().getTypeName())
                .isEqualTo("org.springframework.http.ResponseEntity<java.lang.Void>");
    }

    @Test
    void generatedDtosUseExactTypes() throws NoSuchMethodException {
        assertThat(TimeDepositDto.class.getMethod("getId").getReturnType()).isEqualTo(Integer.class);
        assertThat(TimeDepositDto.class.getMethod("getPlanType").getReturnType()).isEqualTo(String.class);
        // number without a format becomes BigDecimal: amounts reach the client without double noise.
        assertThat(TimeDepositDto.class.getMethod("getBalance").getReturnType()).isEqualTo(BigDecimal.class);
        assertThat(TimeDepositDto.class.getMethod("getDays").getReturnType()).isEqualTo(Integer.class);
        assertThat(TimeDepositDto.class.getMethod("getWithdrawals").getGenericReturnType().getTypeName())
                .isEqualTo(List.class.getName() + "<" + WithdrawalDto.class.getName() + ">");

        assertThat(WithdrawalDto.class.getMethod("getId").getReturnType()).isEqualTo(Integer.class);
        assertThat(WithdrawalDto.class.getMethod("getAmount").getReturnType()).isEqualTo(BigDecimal.class);
        assertThat(WithdrawalDto.class.getMethod("getDate").getReturnType()).isEqualTo(LocalDate.class);
    }

    private static String mapping(Method method) {
        RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
        assertThat(mapping).as(method.getName()).isNotNull();
        String verbs = Arrays.stream(mapping.method()).map(RequestMethod::name).collect(Collectors.joining(","));
        return verbs + " " + String.join(",", mapping.value());
    }
}
