package com.transitiq;
import com.fasterxml.jackson.databind.*;
import java.net.*;
import java.net.http.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="RUN_DB_TESTS",matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiIntegrationTest {
    @LocalServerPort int port;
    ObjectMapper json=new ObjectMapper();
    HttpClient client(){return HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).build();}
    URI uri(String p){return URI.create("http://localhost:"+port+"/api"+p);}
    HttpResponse<String> get(HttpClient c,String path)throws Exception{return c.send(HttpRequest.newBuilder(uri(path)).GET().build(),HttpResponse.BodyHandlers.ofString());}
    HttpResponse<String> post(HttpClient c,String path,Object body)throws Exception{
        var token=json.readTree(get(c,"/csrf").body()).path("token").asText();
        return c.send(HttpRequest.newBuilder(uri(path)).header("Content-Type","application/json").header("X-XSRF-TOKEN",token).POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());
    }
    JsonNode ok(HttpResponse<String> r)throws Exception{assertEquals(200,r.statusCode(),r.body());return json.readTree(r.body());}
    @Test void fullFlow()throws Exception{
        HttpClient admin=client(),driver=client(),passenger=client(),other=client();
        var uid=UUID.randomUUID().toString().substring(0,8);
        var driverEmail="driver-"+uid+"@example.test";var otherEmail="other-"+uid+"@example.test";var pEmail="passenger-"+uid+"@example.test";
        String pw="Test-driver-123";
        ok(post(admin,"/login",Map.of("email","admin@transitiq.local","password",System.getenv("ADMIN_PASSWORD"))));
        ok(post(driver,"/driver-signup",Map.of("email",driverEmail,"name","Dummy driver","password",pw,"phone","0000000000","licence","DEMO")));
        assertEquals(409,post(driver,"/driver-signup",Map.of("email",driverEmail.toUpperCase(Locale.ROOT),"name","Duplicate","password",pw,"phone","0","licence","DEMO")).statusCode());
        var d=ok(post(driver,"/login",Map.of("email",driverEmail,"password",pw)));
        long did=d.path("id").asLong();
        int num=1000000+new Random().nextInt(1000000);
        String route="S1 — AVADI";
        ok(post(admin,"/buses",Map.of("busNumber",num,"route",route,"stopLat",12.823,"stopLon",80.045)));
        ok(post(admin,"/buses",Map.of("busNumber",num+1,"route",route,"stopLat",12.823,"stopLon",80.045)));
        var fleet=ok(get(admin,"/buses"));long a=0,b=0;for(JsonNode bus:fleet){if(bus.path("bus_number").asInt()==num)a=bus.path("id").asLong();if(bus.path("bus_number").asInt()==num+1)b=bus.path("id").asLong();}
        assertTrue(a>0&&b>0);
        assertEquals(403,post(driver,"/trips/start",Map.of("busId",a,"direction","morning")).statusCode());
        ok(post(admin,"/drivers/decision",Map.of("id",did,"approval","APPROVED")));
        ok(post(other,"/driver-signup",Map.of("email",otherEmail,"name","Dummy driver 2","password",pw,"phone","0","licence","DEMO")));
        long oid=ok(post(other,"/login",Map.of("email",otherEmail,"password",pw))).path("id").asLong();
        ok(post(admin,"/drivers/decision",Map.of("id",oid,"approval","APPROVED")));
        ok(post(passenger,"/signup",Map.of("email",pEmail,"name","Dummy rider","password",pw)));
        ok(post(passenger,"/login",Map.of("email",pEmail,"password",pw)));
        assertEquals(403,get(passenger,"/drivers").statusCode());
        assertEquals(403,post(passenger,"/buses",Map.of("busNumber",num+2,"route",route)).statusCode());
        ok(post(passenger,"/favorites",Map.of("busId",a,"favorite",true)));
        assertEquals(a,ok(get(passenger,"/favorites")).get(0).asLong());
        ok(post(passenger,"/favorites",Map.of("busId",a,"favorite",false)));
        assertTrue(ok(get(passenger,"/favorites")).isEmpty());
        long trip=ok(post(driver,"/trips/start",Map.of("busId",a,"direction","morning"))).path("id").asLong();
        assertEquals(409,post(other,"/trips/start",Map.of("busId",a,"direction","morning")).statusCode());
        assertEquals(403,post(other,"/gps",Map.of("tripId",trip,"lat",13,"lon",80,"speed",20)).statusCode());
        var signal=new java.util.concurrent.CompletableFuture<String>();
        var socket=passenger.newWebSocketBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(10))
            .buildAsync(URI.create("ws://localhost:"+port+"/ws/live"),new WebSocket.Listener(){
                public void onOpen(WebSocket ws){ws.request(1);}
                public java.util.concurrent.CompletionStage<?> onText(WebSocket ws,CharSequence data,boolean last){signal.complete(data.toString());return null;}
            }).get(10,java.util.concurrent.TimeUnit.SECONDS);
        try{
            ok(post(driver,"/gps",Map.of("tripId",trip,"lat",13,"lon",80,"speed",20)));
            assertTrue(signal.get(10,java.util.concurrent.TimeUnit.SECONDS).contains("fleet-changed"));
        }finally{socket.abort();}
        boolean visible=false;for(JsonNode bus:ok(get(passenger,"/buses")))if(bus.path("id").asLong()==a)visible=bus.path("live").asBoolean();
        assertTrue(visible);
        ok(post(driver,"/trips/end",Map.of("id",trip)));
        long next=ok(post(driver,"/trips/start",Map.of("busId",b,"direction","evening"))).path("id").asLong();
        ok(post(admin,"/drivers/decision",Map.of("id",did,"approval","SUSPENDED")));
        assertEquals(403,post(driver,"/gps",Map.of("tripId",next,"lat",13,"lon",80,"speed",20)).statusCode());
        assertFalse(ok(get(driver,"/trips/current")).has("id"));
    }
}
