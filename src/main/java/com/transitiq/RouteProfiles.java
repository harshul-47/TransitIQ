package com.transitiq;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class RouteProfiles {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private long lastRequest=0;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    public RouteProfiles(JdbcTemplate db,ObjectMapper json){this.db=db;this.json=json;}
    public record Request(String route,String direction,List<RouteEngine.Stop> stops,boolean verified) {}
    public Optional<RouteEngine.Profile> get(String route,String direction){
        List<String> p=db.queryForList("SELECT payload FROM route_profiles WHERE route=? AND direction=?",String.class,route,direction);
        if(p.isEmpty())return Optional.empty();
        try{return Optional.of(json.readValue(p.get(0),RouteEngine.Profile.class));}catch(Exception e){throw new IllegalStateException("Stored route profile is invalid",e);}
    }
    public Object catalog(){
        try(var in=new ClassPathResource("static/routes.json").getInputStream()){
            return json.readValue(in,new TypeReference<List<Map<String,Object>>>(){});
        }catch(Exception e){throw new IllegalStateException("Route catalogue unavailable",e);}
    }
    @SuppressWarnings("unchecked")
    public List<String> names(String route,String direction){
        for(Map<String,Object> r:(List<Map<String,Object>>)catalog()){
            if((r.get("id")+" — "+r.get("name")).equals(route)){
                List<String> names=new ArrayList<>();
                for(Map<String,Object> s:(List<Map<String,Object>>)r.get("stops"))names.add((String)s.get("name"));
                names.add("SRM KTR Campus");if("evening".equals(direction))Collections.reverse(names);return names;
            }
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unknown route");
    }
    public synchronized RouteEngine.Profile build(Request req){
        if(req==null||req.route==null||req.direction==null||!Set.of("morning","evening").contains(req.direction)||!req.verified||req.stops==null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Verify boarding point coordinates first");
        List<String> expected=names(req.route,req.direction);
        if(req.stops.size()!=expected.size())throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Provide every stop in route order");
        StringJoiner coords=new StringJoiner(";");
        for(int i=0;i<expected.size();i++){
            RouteEngine.Stop s=req.stops.get(i);
            if(s==null||s.point()==null||!expected.get(i).equals(s.name())||!Double.isFinite(s.point().lat())||!Double.isFinite(s.point().lon())||s.point().lat()<12||s.point().lat()>14||s.point().lon()<79||s.point().lon()>81)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid or out-of-order stop: "+expected.get(i));
            coords.add(s.point().lon()+","+s.point().lat());
        }
        // One explicit admin request per route/direction; no routing requests during GPS polling.
        long now=System.nanoTime();
        if(lastRequest!=0&&now-lastRequest<1_100_000_000L)throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Wait before another routing request");
        lastRequest=now;
        try{
            String endpoint=System.getenv().getOrDefault("OSRM_BASE","https://routing.openstreetmap.de/routed-car/route/v1/driving/");
            URI uri=URI.create(endpoint+coords+"?overview=false&steps=true&geometries=geojson");
            HttpResponse<String> response=http.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(60)).header("User-Agent","TransitIQ academic pilot/6.0").GET().build(),HttpResponse.BodyHandlers.ofString());
            if(response.statusCode()!=200)throw new IllegalStateException("Routing provider unavailable");
            JsonNode data=json.readTree(response.body());
            if(!"Ok".equals(data.path("code").asText()))throw new IllegalStateException("No road route");
            for(JsonNode waypoint:data.path("waypoints"))if(waypoint.path("distance").asDouble()>100)throw new IllegalStateException("Stop is more than 100 m from a routable road");
            JsonNode legs=data.path("routes").path(0).path("legs");if(legs.size()!=expected.size()-1)throw new IllegalStateException("Incomplete route");
            List<RouteEngine.Leg> result=new ArrayList<>();
            for(JsonNode leg:legs){
                List<RouteEngine.Point> points=new ArrayList<>();
                for(JsonNode step:leg.path("steps")){
                    for(JsonNode xy:step.path("geometry").path("coordinates")){
                        RouteEngine.Point p=new RouteEngine.Point(xy.path(1).asDouble(),xy.path(0).asDouble());
                        if(points.isEmpty()||!points.get(points.size()-1).equals(p))points.add(p);
                    }
                }
                double distance=leg.path("distance").asDouble();
                if(distance<=0||points.size()<2)throw new IllegalStateException("Zero-length road segment");
                result.add(new RouteEngine.Leg(distance,points));
            }
            var profile=new RouteEngine.Profile(req.route,req.direction,List.copyOf(req.stops),result);
            db.update("INSERT INTO route_profiles(route,direction,payload) VALUES(?,?,?) ON CONFLICT(route,direction) DO UPDATE SET payload=EXCLUDED.payload,updated_at=now()",req.route,req.direction,json.writeValueAsString(profile));
            return profile;
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Routing interrupted");}
        catch(Exception e){throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Road routing failed; verify stops or retry later");}
    }
}
