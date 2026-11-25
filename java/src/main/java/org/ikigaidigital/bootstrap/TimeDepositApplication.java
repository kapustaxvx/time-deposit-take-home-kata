package org.ikigaidigital.bootstrap;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Composition root. Lives outside the domain package so the domain stays framework-free. */
@SpringBootApplication(scanBasePackages = "org.ikigaidigital")
public class TimeDepositApplication {

    public static void main(String[] args) {
        SpringApplication.run(TimeDepositApplication.class, args);
    }
}
