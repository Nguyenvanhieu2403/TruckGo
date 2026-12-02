package com.truckgo.payment.online;

import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Map;

/** Small JSON-over-HTTPS client for gateway APIs; secrets travel only in signed bodies and are never logged. */
final class GatewayHttp {
    private GatewayHttp() { }

    private static final RestClient CLIENT;
    static {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(30));
        CLIENT = RestClient.builder().requestFactory(factory).build();
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> postJson(String url, Map<String, ?> body) {
        return CLIENT.post().uri(url).contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON).body(body).retrieve().body(Map.class);
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> postForm(String url, Map<String, String> form) {
        org.springframework.util.LinkedMultiValueMap<String, String> data = new org.springframework.util.LinkedMultiValueMap<>();
        form.forEach(data::add);
        return CLIENT.post().uri(url).contentType(MediaType.APPLICATION_FORM_URLENCODED).accept(MediaType.APPLICATION_JSON).body(data).retrieve().body(Map.class);
    }

    static String str(Map<String, Object> m, String key) {
        Object v = m == null ? null : m.get(key);
        return v == null ? null : String.valueOf(v);
    }
}
