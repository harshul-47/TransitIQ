package com.transitiq;
import org.springframework.boot.*;import org.springframework.boot.autoconfigure.*;import org.springframework.context.annotation.*;import org.springframework.jdbc.core.JdbcTemplate;import org.springframework.security.config.annotation.web.builders.HttpSecurity;import org.springframework.security.web.SecurityFilterChain;import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;import org.springframework.web.bind.annotation.*;import org.springframework.web.server.ResponseStatusException;import org.springframework.http.HttpStatus;import jakarta.servlet.http.*;import java.util.*;import org.springframework.dao.DataIntegrityViolationException;import org.springframework.transaction.annotation.Transactional;
@SpringBootApplication @RestController @RequestMapping("/api")
public class App {
 public static void main(String[] args){SpringApplication.run(App.class,args);}
 final JdbcTemplate db; final RouteProfiles profiles; final BCryptPasswordEncoder encoder=new BCryptPasswordEncoder(); final String dummyPassword=encoder.encode(UUID.randomUUID().toString());
 App(JdbcTemplate db,RouteProfiles profiles){this.db=db;this.profiles=profiles;}
 @Bean SecurityFilterChain security(HttpSecurity h)throws Exception{return h.csrf(c->c.csrfTokenRepository(org.springframework.security.web.csrf.CookieCsrfTokenRepository.withHttpOnlyFalse())).authorizeHttpRequests(a->a.anyRequest().permitAll()).headers(x->x.frameOptions(f->f.deny())).build();}
 @GetMapping("/health") Object health(){db.queryForObject("SELECT 1",Integer.class);return Map.of("status","UP");}
 @GetMapping("/csrf") Object csrf(org.springframework.security.web.csrf.CsrfToken token){return Map.of("token",token.getToken());}
 @Bean ApplicationRunner seed(){return args->{String pass=System.getenv("ADMIN_PASSWORD");if(Arrays.asList(System.getenv().getOrDefault("SPRING_PROFILES_ACTIVE", "").split(",")).contains("cloud")&&(pass==null||pass.length()<12||pass.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>72))throw new IllegalStateException("Set a valid ADMIN_PASSWORD (12+ characters, max 72 UTF-8 bytes)");if(pass!=null&&pass.length()>=12&&pass.getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=72)db.update("INSERT INTO accounts(name,email,password,role,approval) VALUES('ADMIN','admin@transitiq.local',?,'ADMIN','APPROVED') ON CONFLICT(email) DO UPDATE SET password=EXCLUDED.password WHERE accounts.role='ADMIN'",encoder.encode(pass));};}
 record Credentials(String name,String email,String password,String phone,String licence){} record Location(long tripId,double lat,double lon,double speed){} record Bus(int busNumber,String route,Double stopLat,Double stopLon,String registration,Integer capacity){} record BusUpdate(long id,String route,boolean operational,String registration,Integer capacity){} record Start(long busId,String direction){} record Decision(long id,String approval){} record End(long id){} record Favorite(long busId,boolean favorite){}
 ResponseStatusException error(HttpStatus s){return new ResponseStatusException(s);}
 Map<String,Object> user(HttpSession s){Object id=s.getAttribute("uid");if(id==null)throw error(HttpStatus.UNAUTHORIZED);var rows=db.queryForList("SELECT id,name,email,role,approval FROM accounts WHERE id=?",id);if(rows.isEmpty())throw error(HttpStatus.UNAUTHORIZED);return rows.get(0);}
 Map<String,Object> role(HttpSession s,String r){var u=user(s);if(!r.equals(u.get("role")))throw error(HttpStatus.FORBIDDEN);return u;}
 void register(Credentials c,String role){if(c.name()==null||c.name().length()>120||c.name().isBlank()||c.email()==null||c.email().length()>254||!c.email().strip().matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")||c.email().strip().toLowerCase(Locale.ROOT).endsWith("@transitiq.local")||c.password()==null||c.password().length()<8||c.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>72)throw error(HttpStatus.BAD_REQUEST);if(role.equals("DRIVER")&&(c.phone()==null||c.phone().length()>40||c.phone().isBlank()||c.licence()==null||c.licence().length()>80||c.licence().isBlank()))throw error(HttpStatus.BAD_REQUEST);try{db.update("INSERT INTO accounts(name,email,password,role,approval,phone,licence) VALUES(?,?,?,?,?,?,?)",c.name().strip(),c.email().strip().toLowerCase(Locale.ROOT),encoder.encode(c.password()),role,role.equals("DRIVER")?"PENDING":"APPROVED",c.phone(),c.licence());}catch(DataIntegrityViolationException e){throw error(HttpStatus.CONFLICT);}}
 @PostMapping("/signup") Object signup(@RequestBody Credentials c){register(c,"PASSENGER");return Map.of("ok",true);}
 @PostMapping("/driver-signup") Object driverSignup(@RequestBody Credentials c){register(c,"DRIVER");return Map.of("ok",true);}
 @PostMapping("/login") Object login(@RequestBody Credentials c,HttpServletRequest req){if(c.email()==null||c.email().length()>254||c.password()==null||c.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>72)throw error(HttpStatus.BAD_REQUEST);var rows=db.queryForList("SELECT * FROM accounts WHERE email=?",c.email().strip().toLowerCase(Locale.ROOT));if(!encoder.matches(c.password(),rows.isEmpty()?dummyPassword:(String)rows.get(0).get("password"))||rows.isEmpty())throw error(HttpStatus.UNAUTHORIZED);req.getSession().invalidate();var s=req.getSession(true);s.setAttribute("uid",rows.get(0).get("id"));return user(s);}
 @GetMapping("/me") Object me(HttpSession s){return user(s);}
 @PostMapping("/logout") @Transactional public Object logout(HttpSession s){var u=user(s);db.update("UPDATE trips SET ended_at=now() WHERE driver_id=? AND ended_at IS NULL",u.get("id"));s.invalidate();return Map.of("ok",true);}
 @GetMapping("/drivers") Object drivers(HttpSession s){role(s,"ADMIN");return db.queryForList("SELECT id,name,email,approval,phone,licence FROM accounts WHERE role='DRIVER' ORDER BY id");}
 @PostMapping("/drivers/decision") @Transactional public Object decision(@RequestBody Decision d,HttpSession s){var admin=role(s,"ADMIN");if(d.approval()==null||!Set.of("APPROVED","REJECTED","SUSPENDED").contains(d.approval()))throw error(HttpStatus.BAD_REQUEST);if(db.update("UPDATE accounts SET approval=? WHERE id=? AND role='DRIVER'",d.approval(),d.id())!=1)throw error(HttpStatus.NOT_FOUND);db.update("INSERT INTO approval_audit(driver_id,admin_id,decision) VALUES(?,?,?)",d.id(),admin.get("id"),d.approval());if(!d.approval().equals("APPROVED"))db.update("UPDATE trips SET ended_at=now() WHERE driver_id=? AND ended_at IS NULL",d.id());return Map.of("ok",true);}
 boolean valid(double lat,double lon){return Double.isFinite(lat)&&Double.isFinite(lon)&&Math.abs(lat)<=90&&Math.abs(lon)<=180;}
 @PostMapping("/buses") Object add(@RequestBody Bus b,HttpSession s){role(s,"ADMIN");if(b.busNumber()<=0||(b.stopLat()!=null||b.stopLon()!=null)&&(b.stopLat()==null||b.stopLon()==null||!valid(b.stopLat(),b.stopLon()))||b.route()==null||b.route().isBlank()||(b.registration()!=null&&b.registration().length()>30)||(b.capacity()!=null&&b.capacity()<=0))throw error(HttpStatus.BAD_REQUEST);profiles.names(b.route(),"morning");try{db.update("INSERT INTO buses(label,bus_number,route,stop_lat,stop_lon,registration,capacity) VALUES(?,?,?,?,?,?,?)",String.valueOf(b.busNumber()),b.busNumber(),b.route(),b.stopLat(),b.stopLon(),b.registration(),b.capacity());}catch(DataIntegrityViolationException e){throw error(HttpStatus.CONFLICT);}return Map.of("ok",true);}
 @PostMapping("/trips/start") @Transactional public Object start(@RequestBody Start p,HttpSession s){var u=role(s,"DRIVER");var a=db.queryForMap("SELECT approval FROM accounts WHERE id=? FOR UPDATE",u.get("id"));if(!"APPROVED".equals(a.get("approval")))throw error(HttpStatus.FORBIDDEN);if(p.direction()==null||!Set.of("morning","evening").contains(p.direction()))throw error(HttpStatus.BAD_REQUEST);var available=db.queryForList("SELECT operational FROM buses WHERE id=? AND bus_number IS NOT NULL FOR UPDATE",p.busId());if(available.isEmpty()||!Boolean.TRUE.equals(available.get(0).get("operational")))throw error(HttpStatus.CONFLICT);try{var ids=db.queryForList("INSERT INTO trips(driver_id,bus_id,direction) SELECT ?,id,? FROM buses WHERE id=? AND bus_number IS NOT NULL RETURNING id",u.get("id"),p.direction(),p.busId());if(ids.isEmpty())throw error(HttpStatus.BAD_REQUEST);return ids.get(0);}catch(DataIntegrityViolationException e){throw error(HttpStatus.CONFLICT);}}
 @GetMapping("/trips/current") Object current(HttpSession s){var u=role(s,"DRIVER");var rows=db.queryForList("SELECT id,bus_id,direction FROM trips WHERE driver_id=? AND ended_at IS NULL",u.get("id"));return rows.isEmpty()?Map.of():rows.get(0);}
 @PostMapping("/trips/end") @Transactional public Object end(@RequestBody End p,HttpSession s){var u=user(s);int n=db.update("UPDATE trips SET ended_at=now() WHERE id=? AND ended_at IS NULL AND (driver_id=? OR ?='ADMIN')",p.id(),u.get("id"),u.get("role"));if(n==0)throw error(HttpStatus.CONFLICT);return Map.of("ok",true);}
 @PostMapping("/gps") @Transactional public Object gps(@RequestBody Location p,HttpSession s){var u=role(s,"DRIVER");if(!valid(p.lat(),p.lon())||!Double.isFinite(p.speed())||p.speed()<0||p.speed()>150)throw error(HttpStatus.BAD_REQUEST);var a=db.queryForMap("SELECT approval FROM accounts WHERE id=? FOR UPDATE",u.get("id"));if(!"APPROVED".equals(a.get("approval")))throw error(HttpStatus.FORBIDDEN);var t=db.queryForList("SELECT id,bus_id FROM trips WHERE id=? AND driver_id=? AND ended_at IS NULL FOR UPDATE",p.tripId(),u.get("id"));if(t.isEmpty())throw error(HttpStatus.FORBIDDEN);if(db.queryForObject("SELECT count(*) FROM gps WHERE trip_id=? AND recorded_at>now()-interval '4 seconds'",Integer.class,p.tripId())>0)return Map.of("ok",true,"throttled",true);db.update("INSERT INTO gps(bus_id,trip_id,lat,lon,speed) VALUES(?,?,?,?,?)",t.get(0).get("bus_id"),p.tripId(),p.lat(),p.lon(),p.speed());return Map.of("ok",true);}
 @GetMapping("/buses") Object buses(HttpSession s){
    var viewer=user(s);
    var rows=db.queryForList("SELECT b.id,b.label,b.bus_number,b.route,b.registration,b.capacity,b.operational,t.id AS trip_id,t.direction,g.lat,g.lon,g.speed,g.recorded_at,COALESCE(g.recorded_at>now()-interval '45 seconds',false) AS live, recent.avg_speed FROM buses b LEFT JOIN trips t ON t.bus_id=b.id AND t.ended_at IS NULL LEFT JOIN LATERAL (SELECT * FROM gps WHERE trip_id=t.id ORDER BY recorded_at DESC,id DESC LIMIT 1) g ON true LEFT JOIN LATERAL (SELECT avg(speed) AS avg_speed FROM gps WHERE trip_id=t.id AND recorded_at>now()-interval '60 seconds') recent ON true WHERE b.bus_number IS NOT NULL ORDER BY b.bus_number");
    for(var b:rows){
        if("ADMIN".equals(viewer.get("role"))&&b.get("trip_id")!=null){
            var driver=db.queryForList("SELECT a.name FROM trips t JOIN accounts a ON a.id=t.driver_id WHERE t.id=?",String.class,b.get("trip_id"));
            if(!driver.isEmpty())b.put("driver_name",driver.get(0));
        }
        if(!Boolean.TRUE.equals(b.get("live"))) {b.put("progress",Map.of("status","stale_or_inactive"));continue;}
        var profile=profiles.get((String)b.get("route"),(String)b.get("direction"));
        if(profile.isEmpty()){b.put("progress",Map.of("status","geometry_missing"));continue;}
        double speed=b.get("avg_speed") instanceof Number n?n.doubleValue():0;
        b.put("progress",RouteEngine.progress(profile.get(),new RouteEngine.Point(((Number)b.get("lat")).doubleValue(),((Number)b.get("lon")).doubleValue()),speed));
    }
    return rows;
 }
 @PostMapping("/buses/configure") @Transactional public Object configure(@RequestBody BusUpdate p,HttpSession s){
    role(s,"ADMIN");if(p.route()==null)throw error(HttpStatus.BAD_REQUEST);profiles.names(p.route(),"morning");
    if((p.capacity()!=null&&p.capacity()<=0)||(p.registration()!=null&&p.registration().length()>30))throw error(HttpStatus.BAD_REQUEST);
    if(db.queryForList("SELECT id FROM buses WHERE id=? FOR UPDATE",p.id()).isEmpty())throw error(HttpStatus.NOT_FOUND);
    if(db.queryForObject("SELECT count(*) FROM trips WHERE bus_id=? AND ended_at IS NULL",Integer.class,p.id())>0)throw error(HttpStatus.CONFLICT);
    db.update("UPDATE buses SET route=?,operational=?,registration=?,capacity=? WHERE id=?",p.route(),p.operational(),p.registration(),p.capacity(),p.id());
    return Map.of("ok",true);
 }
 @GetMapping("/favorites") Object favorites(HttpSession s){
    var u=role(s,"PASSENGER");
    return db.queryForList("SELECT bus_id FROM favorites WHERE account_id=? ORDER BY bus_id",Long.class,u.get("id"));
 }
 @PostMapping("/favorites") Object favorite(@RequestBody Favorite f,HttpSession s){
    var u=role(s,"PASSENGER");
    if(db.queryForList("SELECT id FROM buses WHERE id=? AND bus_number IS NOT NULL",f.busId()).isEmpty())throw error(HttpStatus.NOT_FOUND);
    if(f.favorite())db.update("INSERT INTO favorites(account_id,bus_id) VALUES(?,?) ON CONFLICT DO NOTHING",u.get("id"),f.busId());
    else db.update("DELETE FROM favorites WHERE account_id=? AND bus_id=?",u.get("id"),f.busId());
    return Map.of("ok",true);
 }
 @GetMapping("/routes/catalog") Object catalog(){return profiles.catalog();}
 @GetMapping("/routes/profile") Object profile(@RequestParam String route,@RequestParam String direction,HttpSession s){
    user(s);return profiles.get(route,direction).<Object>map(v->v).orElse(Map.of("status","geometry_missing"));
 }
 @PostMapping("/routes/profile") Object saveProfile(@RequestBody RouteProfiles.Request p,HttpSession s){role(s,"ADMIN");return profiles.build(p);}
 @GetMapping("/trips/history") Object history(HttpSession s){
    var u=user(s);String r=(String)u.get("role");if(!Set.of("ADMIN","DRIVER").contains(r))throw error(HttpStatus.FORBIDDEN);
    return db.queryForList("SELECT t.id,b.bus_number,b.route,t.direction,t.started_at,t.ended_at,CASE WHEN ?='ADMIN' THEN a.name ELSE NULL END AS driver_name,round(extract(epoch FROM (coalesce(t.ended_at,now())-t.started_at))/60,1) AS duration_min FROM trips t JOIN buses b ON b.id=t.bus_id JOIN accounts a ON a.id=t.driver_id WHERE (?='ADMIN' OR t.driver_id=?) ORDER BY t.started_at DESC LIMIT 100",r,r,u.get("id"));
 }
 @GetMapping("/analytics") Object analytics(HttpSession s){role(s,"ADMIN");return db.queryForList("SELECT b.label,count(g.id) AS samples,round(avg(g.speed)::numeric,1) AS avg_speed FROM buses b LEFT JOIN gps g ON b.id=g.bus_id WHERE b.bus_number IS NOT NULL GROUP BY b.id ORDER BY b.id");}
 @GetMapping("/analytics/summary") Object summary(HttpSession s){
    role(s,"ADMIN");
    return db.queryForList("""
      WITH samples AS (
        SELECT trip_id,lat,lon,recorded_at,
          lag(lat) OVER w AS prev_lat,lag(lon) OVER w AS prev_lon,lag(recorded_at) OVER w AS prev_time
        FROM gps WHERE trip_id IS NOT NULL
        WINDOW w AS (PARTITION BY trip_id ORDER BY recorded_at,id)
      ), steps AS (
        SELECT trip_id,
          CASE WHEN prev_time IS NOT NULL AND recorded_at-prev_time BETWEEN interval '1 second' AND interval '45 seconds'
          THEN 12742*asin(sqrt(least(1.0,power(sin(radians(lat-prev_lat)/2),2)+cos(radians(prev_lat))*cos(radians(lat))*power(sin(radians(lon-prev_lon)/2),2))))
          ELSE 0 END AS km
        FROM samples
      ), distances AS (SELECT trip_id,sum(CASE WHEN km<=2 THEN km ELSE 0 END) AS km FROM steps GROUP BY trip_id)
      SELECT b.route, count(t.id) AS completed_trips,
      round(avg(extract(epoch FROM (t.ended_at-t.started_at))/60),1) AS avg_duration_min,
      round(coalesce(sum(d.km),0)::numeric,2) AS sampled_distance_km
      FROM trips t JOIN buses b ON b.id=t.bus_id LEFT JOIN distances d ON d.trip_id=t.id
      WHERE t.ended_at IS NOT NULL GROUP BY b.route ORDER BY b.route
      """);
 }

}
