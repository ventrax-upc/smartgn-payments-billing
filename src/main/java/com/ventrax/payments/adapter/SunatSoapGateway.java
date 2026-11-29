package com.ventrax.payments.adapter;

import com.ventrax.payments.application.TaxGateway;

import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.Base64;
import java.util.regex.Pattern;

public class SunatSoapGateway implements TaxGateway {
    public static final String PRODUCTION_ENDPOINT =
            "https://e-factura.sunat.gob.pe/ol-ti-itcpfegem/billService";
    public static final String BETA_ENDPOINT =
            "https://e-beta.sunat.gob.pe/ol-ti-itcpfegem-beta/billService";
    private static final Pattern DOCUMENT_FAULT =
            Pattern.compile("(?:[^:]+:)?Client\\.([123]\\d{3})");

    private final URI endpoint;
    private final String user, password;
    private final boolean testMode;
    private final HttpClient http;

    public SunatSoapGateway(String endpoint, String user, String password, boolean testMode) {
        this.endpoint = URI.create(endpoint);
        this.user = user;
        this.password = password;
        this.testMode = testMode;
        boolean loopback = "http".equals(this.endpoint.getScheme())
                && ("localhost".equals(this.endpoint.getHost()) || "127.0.0.1".equals(this.endpoint.getHost()))
                && this.endpoint.getRawUserInfo() == null;
        if (!(testMode ? BETA_ENDPOINT.equals(endpoint) || loopback
                : PRODUCTION_ENDPOINT.equals(endpoint))) {
            throw new IllegalArgumentException("Invalid SUNAT endpoint for the configured environment");
        }
        if (!testMode && (user.isBlank() || password.isBlank()
                || user.toUpperCase(java.util.Locale.ROOT).endsWith("MODDATOS")
                || password.equalsIgnoreCase("MODDATOS"))) {
            throw new IllegalArgumentException("Production SUNAT SOL credentials are required");
        }
        http =
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(5))
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build();
    }

    private org.w3c.dom.Document request(String body) {
        String xml =
                "<soapenv:Envelope xmlns:soapenv='http://schemas.xmlsoap.org/soap/envelope/'"
                    + " xmlns:ser='http://service.sunat.gob.pe'"
                    + " xmlns:wsse='http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd'><soapenv:Header><wsse:Security><wsse:UsernameToken><wsse:Username>"
                        + XmlSupport.escape(user)
                        + "</wsse:Username><wsse:Password>"
                        + XmlSupport.escape(password)
                        + "</wsse:Password></wsse:UsernameToken></wsse:Security></soapenv:Header><soapenv:Body>"
                        + body
                        + "</soapenv:Body></soapenv:Envelope>";
        try {
            var response =
                    http.send(
                            HttpRequest.newBuilder(endpoint)
                                    .timeout(Duration.ofSeconds(15))
                                    .header("Content-Type", "text/xml; charset=utf-8")
                                    .header("SOAPAction", "")
                                    .POST(HttpRequest.BodyPublishers.ofString(xml))
                                    .build(),
                            info -> HttpResponse.BodySubscribers.limiting(
                                    HttpResponse.BodySubscribers.ofByteArray(), 3_000_000));
            var doc = XmlSupport.parse(response.body());
            if (XmlSupport.first(doc, "Fault") != null) {
                String code = XmlSupport.first(doc, "faultcode");
                String description = XmlSupport.first(doc, "faultstring");
                var documentFault = DOCUMENT_FAULT.matcher(code == null ? "" : code.strip());
                if (documentFault.matches()) {
                    throw new TaxGateway.Rejected(documentFault.group(1),
                            description == null ? "SUNAT rejected the request" : description.strip());
                }
                throw new IllegalStateException("SUNAT SOAP fault"
                        + (code != null && code.matches("[A-Za-z0-9:._-]{1,48}") ? " (" + code + ")" : ""));
            }
            if (response.statusCode() != 200)
                throw new IllegalStateException("SUNAT HTTP status " + response.statusCode());
            return doc;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("SUNAT request interrupted");
        } catch (java.io.IOException e) {
            throw new IllegalStateException("SUNAT connection, timeout or response size failure");
        }
    }

    public Receipt submit(String name, byte[] zip) {
        var doc =
                request(
                        "<ser:sendSummary><fileName>"
                                + XmlSupport.escape(name)
                                + ".zip</fileName><contentFile>"
                                + Base64.getEncoder().encodeToString(zip)
                                + "</contentFile></ser:sendSummary>");
        String ticket = XmlSupport.first(doc, "ticket");
        if (ticket == null || ticket.isBlank() || ticket.length() > 100)
            throw new IllegalStateException("SUNAT ticket missing");
        return new Receipt("SUBMITTED", ticket, "Summary submitted", null);
    }

    public Receipt poll(String ticket) {
        var doc =
                request(
                        "<ser:getStatus><ticket>"
                                + XmlSupport.escape(ticket)
                                + "</ticket></ser:getStatus>");
        String status = XmlSupport.first(doc, "statusCode");
        if ("98".equals(status)) return new Receipt("SUBMITTED", ticket, "Processing", null);
        String content = XmlSupport.first(doc, "content");
        if (!("0".equals(status) || "99".equals(status)) || content == null || content.isBlank())
            throw new IllegalStateException("Invalid SUNAT status");
        byte[] zip = Base64.getMimeDecoder().decode(content);
        var cdr = XmlSupport.parse(XmlSupport.unzipXml(zip));
        String code = XmlSupport.first(cdr, "ResponseCode"),
                description = XmlSupport.first(cdr, "Description");
        if (code == null || !code.matches("[0-9]{1,4}"))
            throw new IllegalStateException("Invalid SUNAT CDR response code");
        if ("99".equals(status) && "0".equals(code))
            throw new IllegalStateException("Conflicting SUNAT ticket and CDR status");
        boolean observed = cdr.getElementsByTagNameNS("*", "Note").getLength() > 0;
        return new Receipt(
                (testMode ? "TEST_" : "")
                        + ("0".equals(code) ? (observed ? "OBSERVED" : "ACCEPTED") : "REJECTED"),
                ticket,
                code + ": " + description,
                zip);
    }

    public boolean testMode() {
        return testMode;
    }
}
