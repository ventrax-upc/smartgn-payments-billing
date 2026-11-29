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
            if (!testMode && (env.matchesProfiles("local") || !cfg.configured())) {
                throw new IllegalStateException(
                        "Production SUNAT requires a non-local profile and issuer signing configuration");
            }
            String endpoint = env.getProperty("smartgn.tax.endpoint", "");
            String user = env.getProperty("smartgn.tax.user", "");
            String password = env.getProperty("smartgn.tax.password", "");
            return new SunatSoapGateway(
                    endpoint.isBlank()
                            ? (testMode ? SunatSoapGateway.BETA_ENDPOINT : SunatSoapGateway.PRODUCTION_ENDPOINT)
                            : endpoint,
                    user.isBlank() && testMode ? cfg.ruc + "MODDATOS" : user,
                    password.isBlank() && testMode ? "MODDATOS" : password,
                    testMode);
        }
        if (cfg.mode.equals("local") && env.matchesProfiles("local")) return new LocalTaxGateway();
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
