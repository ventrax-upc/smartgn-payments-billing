package com.ventrax.payments.adapter;

public class SunatBetaGateway extends SunatSoapGateway {
    public SunatBetaGateway(String endpoint, String user, String password) {
        super(endpoint, user, password, true);
    }
}
