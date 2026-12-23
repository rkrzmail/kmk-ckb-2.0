package com.kmkbe.feign.config;

import feign.Response;
import feign.codec.ErrorDecoder;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class ConfinsR3ErrorDecoder implements ErrorDecoder {
    private final ErrorDecoder delegate = new ErrorDecoder.Default();

    @Override
    public Exception decode(String methodKey, Response response) {
        log.info("Confins Feign error {} while {}", response.status(), methodKey);
        return delegate.decode(methodKey, response);
    }
}
