package com.campuslearn.ai.support;

import com.campuslearn.ai.config.InternalSignProperties;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 内部签名 MockMvc 请求构造（T2.5/T2.6/T2.11/T2.12 契约测试）：复用 T2.4 的
 * {@link InternalSignTestSupport} 独立实现，保证“签发”与生产“验签”互不引用。
 */
public final class SignedMockMvc {

    private SignedMockMvc() {
    }

    public static MockHttpServletRequestBuilder signedPost(InternalSignProperties properties, String path,
                                                           byte[] body, String traceId) {
        String nonce = InternalSignTestSupport.newNonce();
        long timestamp = System.currentTimeMillis();
        return InternalSignTestSupport.signed(post(path)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(body),
                "POST", path, null, body,
                properties.getSecret(), InternalSignTestSupport.DEFAULT_CALLER,
                timestamp, nonce, traceId);
    }

    public static MockHttpServletRequestBuilder signedPut(InternalSignProperties properties, String path,
                                                          byte[] body, String traceId) {
        String nonce = InternalSignTestSupport.newNonce();
        long timestamp = System.currentTimeMillis();
        return InternalSignTestSupport.signed(put(path)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(body),
                "PUT", path, null, body,
                properties.getSecret(), InternalSignTestSupport.DEFAULT_CALLER,
                timestamp, nonce, traceId);
    }

    /** GET 无 body：签名串 query 段用调用方传入的原始 query 串（可为 null）。 */
    public static MockHttpServletRequestBuilder signedGet(InternalSignProperties properties, String path,
                                                          String rawQuery, String traceId) {
        String nonce = InternalSignTestSupport.newNonce();
        long timestamp = System.currentTimeMillis();
        String uri = rawQuery == null || rawQuery.isEmpty() ? path : path + "?" + rawQuery;
        return InternalSignTestSupport.signed(get(uri),
                "GET", path, rawQuery, null,
                properties.getSecret(), InternalSignTestSupport.DEFAULT_CALLER,
                timestamp, nonce, traceId);
    }

    /** DELETE 无 body：签名按空 body 的 sha256（§2.1）。 */
    public static MockHttpServletRequestBuilder signedDelete(InternalSignProperties properties, String path,
                                                             String traceId) {
        String nonce = InternalSignTestSupport.newNonce();
        long timestamp = System.currentTimeMillis();
        return InternalSignTestSupport.signed(delete(path),
                "DELETE", path, null, null,
                properties.getSecret(), InternalSignTestSupport.DEFAULT_CALLER,
                timestamp, nonce, traceId);
    }
}
