package dev.brokoli.pipeline;

import java.util.Map;
import java.util.Optional;

interface ApiRequest {

    String url();

    String method();

    Map<String, String> headers();

    Map<String, String> params();

    Optional<Object> body();

    Optional<String> connId();

    Optional<String> sourceType();

    NodeOptions node();
}
