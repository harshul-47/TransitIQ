package com.transitiq;

import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.*;
import org.springframework.web.servlet.*;
import org.springframework.web.servlet.config.annotation.*;
import org.springframework.web.socket.*;
import org.springframework.web.socket.config.annotation.*;
import org.springframework.web.socket.handler.*;
import org.springframework.web.socket.server.HandshakeInterceptor;

/** Shows only a data-change signal; authenticated REST endpoints supply actual data.
 *  Same-origin handshake, no client-write messages. One node (Render free service). */
@Configuration
@EnableWebSocket
public class LiveUpdates implements WebSocketConfigurer, WebMvcConfigurer {
    private final Map<String,WebSocketSession> clients=new ConcurrentHashMap<>();
    private final TextWebSocketHandler handler=new TextWebSocketHandler(){
        @Override public void afterConnectionEstablished(WebSocketSession session)throws Exception{
            if(clients.size()>=200){session.close(CloseStatus.POLICY_VIOLATION);return;}
            clients.put(session.getId(),new ConcurrentWebSocketSessionDecorator(session,3000,8192));
        }
        @Override protected void handleTextMessage(WebSocketSession session,TextMessage message)throws Exception{
            // Read-only protocol. Clients do not submit GPS or commands over this channel.
            session.close(CloseStatus.POLICY_VIOLATION);
        }
        @Override public void afterConnectionClosed(WebSocketSession session,CloseStatus status){clients.remove(session.getId());}
        @Override public void handleTransportError(WebSocketSession session,Throwable e)throws Exception{
            clients.remove(session.getId());if(session.isOpen())session.close(CloseStatus.SERVER_ERROR);
        }
    };
    @Override public void registerWebSocketHandlers(WebSocketHandlerRegistry registry){
        registry.addHandler(handler,"/ws/live").addInterceptors(new HandshakeInterceptor(){
            @Override public boolean beforeHandshake(ServerHttpRequest request,ServerHttpResponse response,WebSocketHandler ws,Map<String,Object> attributes){
                if(!(request instanceof ServletServerHttpRequest servlet))return false;
                HttpSession session=servlet.getServletRequest().getSession(false);
                if(session==null||session.getAttribute("uid")==null)return false;
                attributes.put("httpSession",session);return true;
            }
            @Override public void afterHandshake(ServerHttpRequest request,ServerHttpResponse response,WebSocketHandler ws,Exception ex){}
        }); // Default allowed origin is same-origin only.
    }
    @Override public void addInterceptors(InterceptorRegistry registry){
        registry.addInterceptor(new HandlerInterceptor(){
            @Override public void afterCompletion(HttpServletRequest request,HttpServletResponse response,Object target,Exception ex){
                if("POST".equals(request.getMethod())&&response.getStatus()>=200&&response.getStatus()<300&&ex==null)publish(request.getRequestURI().endsWith("/routes/profile"));
            }
        }).addPathPatterns("/api/gps","/api/buses","/api/buses/configure","/api/trips/start","/api/trips/end","/api/drivers/decision","/api/driver-signup","/api/routes/profile","/api/logout");
    }
    private void publish(boolean routeChanged){
        for(var entry:clients.entrySet()){
            var client=entry.getValue();
            try{
                HttpSession session=(HttpSession)client.getAttributes().get("httpSession");
                if(!client.isOpen()||session==null||session.getAttribute("uid")==null){clients.remove(entry.getKey());if(client.isOpen())client.close();continue;}
                client.sendMessage(new TextMessage(routeChanged?"{\"type\":\"route-changed\"}":"{\"type\":\"fleet-changed\"}"));
            }catch(IOException|IllegalStateException e){clients.remove(entry.getKey());try{client.close();}catch(Exception ignored){}}
        }
    }
}
