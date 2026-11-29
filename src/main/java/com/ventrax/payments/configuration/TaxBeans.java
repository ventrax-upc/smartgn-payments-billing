package com.ventrax.payments.configuration;

import com.ventrax.payments.adapter.*;
import com.ventrax.payments.application.TaxGateway;

import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;

@Configuration
public class TaxBeans {
    @Bean
    TaxGateway taxGateway(TaxConfiguration cfg, Environment env) {
        if (cfg.mode.equals("beta") || cfg.mode.equals("production")) {
            boolean testMode = cfg.mode.equals("beta");
            if (!testMode && (env.matchesProfiles("local", "sandbox") || !cfg.configured())) {
                throw new IllegalStateException(
                        "Production SUNAT requires a live payment profile and issuer signing configuration");
            }
            String endpoint = env.getProperty("smartgn.tax.endpoint", "");
            String user = env.getProperty("smartgn.tax.user", "");
            String password = env.getProperty("smartgn.tax.password", "");
            if (testMode && (!endpoint.isBlank() && !SunatSoapGateway.BETA_ENDPOINT.equals(endpoint))) {
                throw new IllegalStateException("SUNAT Beta requires the official Beta endpoint");
            }
            if (testMode && (!user.isBlank() && !user.equalsIgnoreCase(cfg.ruc + "MODDATOS")
                    || !password.isBlank() && !password.equalsIgnoreCase("MODDATOS"))) {
                throw new IllegalStateException("SUNAT Beta requires the issuer's MODDATOS credentials");
            }
            return new SunatSoapGateway(
                    endpoint.isBlank()
                            ? (testMode ? SunatSoapGateway.BETA_ENDPOINT : SunatSoapGateway.PRODUCTION_ENDPOINT)
                            : endpoint,
                    user.isBlank() && testMode ? cfg.ruc + "MODDATOS" : user,
                    password.isBlank() && testMode ? "MODDATOS" : password,
                    testMode);
        }
        if (cfg.mode.equals("local") && env.matchesProfiles("local")) return new LocalTaxGateway();
        if (!cfg.mode.equals("disabled")) {
            throw new IllegalStateException("Invalid SUNAT mode for the configured Spring profiles");
        }
        return new TaxGateway() {
            public Receipt submit(String n, byte[] z) {
                throw new IllegalStateException("Tax gateway disabled");
            }

            public Receipt poll(String t) {
                throw new IllegalStateException("Tax gateway disabled");
            }

            public boolean testMode() {
                return true;
            }
        };
    }
}
