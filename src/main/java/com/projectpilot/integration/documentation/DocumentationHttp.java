package com.projectpilot.integration.documentation;

import com.projectpilot.exceptions.custom.ApiException;
import java.net.*;
import java.util.*;
import org.apache.hc.client5.http.SystemDefaultDnsResolver;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.util.Timeout;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import static org.springframework.http.HttpStatus.*;

@Component
public class DocumentationHttp {
    private final Set<String> allowed;
    public DocumentationHttp(@Value("${pilot.documentation-hosts:}") String hosts) {
        allowed=new HashSet<>(Arrays.stream(hosts.toLowerCase(Locale.ROOT).split(",")).map(String::strip).toList());
    }

    public URI check(String url) {
        URI uri;
        try { uri=URI.create(url); }
        catch(IllegalArgumentException ex) { throw new ApiException(BAD_REQUEST); }
        if(!"https".equals(uri.getScheme()) || uri.getHost()==null || uri.getUserInfo()!=null ||
            uri.getPort()!=-1 || uri.getFragment()!=null || uri.getQuery()!=null ||
            !uri.getHost().matches("[a-zA-Z0-9.-]+[.][a-zA-Z]{2,}") ||
            !allowed.contains(uri.getHost().toLowerCase(Locale.ROOT))) throw new ApiException(FORBIDDEN);
        return uri;
    }

    private static class PublicDns extends SystemDefaultDnsResolver {
        @Override public InetAddress[] resolve(String host) throws UnknownHostException {
            var addresses=Arrays.stream(InetAddress.getAllByName(host)).filter(ip -> {
                if(!(ip instanceof Inet4Address) || ip.isSiteLocalAddress() || ip.isLinkLocalAddress()
                    || ip.isLoopbackAddress() || ip.isMulticastAddress()) return false;
                byte[] bytes=ip.getAddress();
                int a=bytes[0]&255,b=bytes[1]&255,c=bytes[2]&255;
                return a>0 && a<224 && !(a==100 && b>=64 && b<=127)
                    && !(a==192 && (b==0 || b==88 && c==99)) && !(a==198 && (b==18 || b==19 || b==51 && c==100))
                    && !(a==203 && b==0 && c==113);
            }).toArray(InetAddress[]::new);
            if(addresses.length==0) throw new UnknownHostException();
            return addresses;
        }
    }

    public record Page(String name,byte[] data) {}

    public Page fetch(String url) throws Exception {
        URI uri=check(url);
        var manager=PoolingHttpClientConnectionManagerBuilder.create().setDnsResolver(new PublicDns()).build();
        var config=RequestConfig.custom().setConnectTimeout(Timeout.ofSeconds(5))
            .setResponseTimeout(Timeout.ofSeconds(10)).build();
        try(var client=HttpClients.custom().setConnectionManager(manager).setDefaultRequestConfig(config)
            .disableAutomaticRetries().disableCookieManagement().disableRedirectHandling().build()) {
            return client.execute(new HttpGet(uri),response -> {
                if(response.getCode()!=200 || response.getEntity()==null) throw new ApiException(BAD_GATEWAY);
                String mime=Objects.toString(response.getEntity().getContentType(),"").split(";")[0].trim();
                String name=switch(mime) {
                    case "text/html","application/xhtml+xml" -> "page.html";
                    case "application/pdf" -> "page.pdf";
                    case "text/plain","text/markdown" -> "page.txt";
                    case "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "page.docx";
                    default -> throw new ApiException(UNSUPPORTED_MEDIA_TYPE);
                };
                byte[] bytes=response.getEntity().getContent().readNBytes(5242881);
                if(bytes.length>5242880) throw new ApiException(PAYLOAD_TOO_LARGE);
                return new Page(name,bytes);
            });
        }
    }
}
