package com.transitiq;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.time.*;
import java.util.concurrent.*;
import org.springframework.stereotype.Component;

/** Best-effort single-instance pilot rate limit; not a distributed abuse defense. */
@Component
public class RequestLimits implements Filter {
    private record Bucket(long start,int count) {}
    private final ConcurrentHashMap<String,Bucket> limits=new ConcurrentHashMap<>();
    @Override public void doFilter(ServletRequest in, ServletResponse out, FilterChain chain)throws IOException,ServletException {
        HttpServletRequest r=(HttpServletRequest)in;HttpServletResponse response=(HttpServletResponse)out;
        if(r.getContentLengthLong()>262144){response.sendError(413);return;}
        String path=r.getRequestURI();
        if("POST".equals(r.getMethod())&&(path.equals("/api/login")||path.equals("/api/signup")||path.equals("/api/driver-signup")||path.equals("/api/routes/profile"))){
            long now=System.currentTimeMillis();long period=300000;
            limits.entrySet().removeIf(e->now-e.getValue().start>period);
            if(limits.size()>10000){response.sendError(429);return;}
            String kind=path.equals("/api/login")?"login":path.equals("/api/routes/profile")?"route":"register";
            int max=kind.equals("login")?30:kind.equals("route")?3:12;
            Bucket b=limits.compute(r.getRemoteAddr()+"|"+kind,(k,v)->v==null||now-v.start>period?new Bucket(now,1):new Bucket(v.start,v.count+1));
            if(b.count>max){response.setHeader("Retry-After","300");response.sendError(429);return;}
        }
        chain.doFilter(in,out);
    }
}
