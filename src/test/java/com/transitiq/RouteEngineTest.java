package com.transitiq;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class RouteEngineTest {
  RouteEngine.Point p(double lon){return new RouteEngine.Point(13,lon);}
  RouteEngine.Profile profile(){
    var a=p(80);var b=p(80.04);var c=p(80.07);
    return new RouteEngine.Profile("TEST","morning",List.of(new RouteEngine.Stop("A",a),new RouteEngine.Stop("B",b),new RouteEngine.Stop("C",c)),List.of(new RouteEngine.Leg(5000,List.of(a,b)),new RouteEngine.Leg(4000,List.of(b,c))));
  }
  @Test void betweenStops(){
    var result=RouteEngine.progress(profile(),p(80.016),30);
    assertEquals("matched",result.get("status"));
    assertEquals(7000L,result.get("remaining_m"));
    var stops=(List<?>)result.get("stops");
    assertEquals(3000L,((Map<?,?>)stops.get(1)).get("remaining_m"));
    assertEquals(7000L,((Map<?,?>)stops.get(2)).get("remaining_m"));
  }
  @Test void offRoute(){assertEquals("off_route",RouteEngine.progress(profile(),new RouteEngine.Point(13.1,80.025),30).get("status"));}
  @Test void geofenceEntry(){
    var inside=(List<?>)RouteEngine.progress(profile(),p(80.04),25).get("geofences");
    assertEquals(1,inside.size());assertEquals("B",((Map<?,?>)inside.get(0)).get("name"));
    assertTrue(((List<?>)RouteEngine.progress(profile(),p(80.016),30).get("geofences")).isEmpty());
  }
  @Test void noEtaWhenStationary(){var rows=(List<?>)RouteEngine.progress(profile(),p(80.016),0).get("stops");assertFalse(((Map<?,?>)rows.get(1)).containsKey("eta_min"));}
}
