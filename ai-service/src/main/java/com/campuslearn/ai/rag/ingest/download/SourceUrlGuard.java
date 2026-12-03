package com.campuslearn.ai.rag.ingest.download;

import com.campuslearn.ai.config.RagIngestProperties;
import com.campuslearn.ai.rag.ingest.IngestFailureException;
import com.campuslearn.ai.rag.ingest.IngestFailCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 下载源地址安全校验（T2.4：SSRF 基础防护）。
 *
 * <p>防线（只做基础防护，DNS 重绑定/出口网关级防护不在本任务范围）：
 * <ol>
 *   <li>仅允许配置的 http/https 协议，禁止 {@code file:}/{@code ftp:} 等本地/其它协议；</li>
 *   <li>URL 必须含 host，且禁止 userinfo（避免凭据出现在日志/请求头）；</li>
 *   <li>{@code allow-private-addresses=false}（生产默认）时解析主机名，任一地址为
 *       回环/任意本地/链路本地/站点本地/多播/IPv6 unique-local/运营商级 NAT 即拒绝；</li>
 *   <li>下载客户端禁止跟随重定向（避免 302 绕过首跳校验进入内网）。</li>
 * </ol>
 *
 * <p>说明：{@code allow-private-addresses=true} 仅用于 test profile 的本机 fixture，
 * 生产 application.yml 固定 false。
 */
@Slf4j
@Component
public class SourceUrlGuard {

    private final RagIngestProperties properties;

    public SourceUrlGuard(RagIngestProperties properties) {
        this.properties = properties;
    }

    /**
     * 校验并返回规范化 URI；违规统一 {@link IngestFailCode#STORAGE_FAILED} + 不可重试。
     */
    public URI validate(String rawUrl) {
        URI uri;
        try {
            uri = new URI(rawUrl == null ? "" : rawUrl.trim());
        } catch (URISyntaxException e) {
            throw reject("sourceUrl 非法");
        }
        if (!uri.isAbsolute() || uri.getHost() == null || uri.getHost().isBlank()) {
            throw reject("sourceUrl 必须为含主机的绝对地址");
        }
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        List<String> allowed = properties.getAllowedSchemes() == null
                ? List.of("http", "https")
                : properties.getAllowedSchemes();
        if (allowed.stream().noneMatch(s -> s.equalsIgnoreCase(scheme))) {
            throw reject("sourceUrl 协议不被允许");
        }
        if (uri.getUserInfo() != null) {
            throw reject("sourceUrl 不允许携带用户凭据");
        }
        if (!properties.isAllowPrivateAddresses()) {
            for (InetAddress address : resolve(uri.getHost())) {
                if (isBlocked(address)) {
                    log.warn("source url rejected by ssrf policy host={}", uri.getHost());
                    throw reject("sourceUrl 指向受限网络地址");
                }
            }
        }
        return uri;
    }

    private List<InetAddress> resolve(String host) {
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            List<InetAddress> result = new ArrayList<>(addresses.length);
            for (InetAddress address : addresses) {
                result.add(address);
            }
            return result;
        } catch (UnknownHostException e) {
            // DNS 失败属于网络/存储侧问题：记录信息，不可重试由上层统一映射
            throw new IngestFailureException(IngestFailCode.STORAGE_FAILED, false, "sourceUrl 主机无法解析", e);
        }
    }

    static boolean isBlocked(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress()
                || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }
        byte[] raw = address.getAddress();
        if (raw.length == 4) {
            int first = raw[0] & 0xFF;
            int second = raw[1] & 0xFF;
            // 运营商级 NAT 100.64.0.0/10（RFC 6598）
            if (first == 100 && second >= 64 && second <= 127) {
                return true;
            }
            // 0.0.0.0/8 与保留 240.0.0.0/4
            return first == 0 || first >= 240;
        }
        if (raw.length == 16) {
            // IPv6 unique-local fc00::/7
            return (raw[0] & 0xFE) == 0xFC;
        }
        return true;
    }

    private static IngestFailureException reject(String message) {
        return new IngestFailureException(IngestFailCode.STORAGE_FAILED, false, message);
    }
}
