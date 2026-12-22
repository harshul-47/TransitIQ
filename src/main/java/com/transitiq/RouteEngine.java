package com.transitiq;

import java.util.*;

/** Distance along an explicitly approved road polyline, not straight-line ETA. */
public final class RouteEngine {
    private RouteEngine() {}
    public record Point(double lat, double lon) {}
    public record Stop(String name, Point point) {}
    public record Leg(double meters, List<Point> path) {}
    public record Profile(String route, String direction, List<Stop> stops, List<Leg> legs) {}
    public static double meters(Point a, Point b) {
        double dp=Math.toRadians(b.lat-a.lat), dl=Math.toRadians(b.lon-a.lon);
        double h=Math.pow(Math.sin(dp/2),2)+Math.cos(Math.toRadians(a.lat))*Math.cos(Math.toRadians(b.lat))*Math.pow(Math.sin(dl/2),2);
        return 6371000*2*Math.asin(Math.sqrt(Math.min(1,h)));
    }
    private record Match(double along, double offset) {}
    private static Match project(Point p, Point a, Point b, double before, double length) {
        double scale=111195.0, cos=Math.cos(Math.toRadians(p.lat));
        double ax=(a.lon-p.lon)*scale*cos, ay=(a.lat-p.lat)*scale;
        double bx=(b.lon-p.lon)*scale*cos, by=(b.lat-p.lat)*scale;
        double dx=bx-ax,dy=by-ay, norm=dx*dx+dy*dy;
        double t=norm==0?0:Math.max(0,Math.min(1,-(ax*dx+ay*dy)/norm));
        return new Match(before+t*length,Math.hypot(ax+t*dx,ay+t*dy));
    }
    public static Map<String,Object> progress(Profile profile, Point gps, double speedKmh) {
        Map<String,Object> result=new LinkedHashMap<>(match(profile,gps,speedKmh));
        List<Map<String,Object>> geofences=new ArrayList<>();
        for(int i=0;i<profile.stops.size();i++){
            Stop stop=profile.stops.get(i);
            double distance=meters(gps,stop.point);
            if(distance<=100)geofences.add(Map.of("index",i,"name",stop.name,"distance_m",Math.round(distance)));
        }
        result.put("geofences",geofences);
        return result;
    }
    private static Map<String,Object> match(Profile profile, Point gps, double speedKmh) {
        List<Match> candidates=new ArrayList<>();
        List<Double> offsets=new ArrayList<>(); offsets.add(0.0);
        double before=0;
        for(Leg leg:profile.legs){
            double measured=0; List<Point> path=leg.path;
            for(int j=1;j<path.size();j++) measured+=meters(path.get(j-1),path.get(j));
            if(measured<=0 || leg.meters<=0) return Map.of("status","geometry_invalid");
            double cumulative=0;
            for(int j=1;j<path.size();j++){
                double length=meters(path.get(j-1),path.get(j))*leg.meters/measured;
                candidates.add(project(gps,path.get(j-1),path.get(j),before+cumulative,length)); cumulative+=length;
            }
            before+=leg.meters; offsets.add(before);
        }
        if(candidates.isEmpty()) return Map.of("status","geometry_missing");
        Match closest=Collections.min(candidates,Comparator.comparingDouble(Match::offset));
        if(closest.offset>100) return Map.of("status","off_route","offset_m",Math.round(closest.offset));
        // Avoid false progress where a road doubles back or overlaps itself.
        for(Match m:candidates) if(Math.abs(m.along-closest.along)>250&&m.offset<closest.offset+15)
            return Map.of("status","ambiguous","offset_m",Math.round(closest.offset));
        int previous=0;
        for(int i=1;i<offsets.size();i++) if(offsets.get(i)<=closest.along+1) previous=i;
        List<Map<String,Object>> stops=new ArrayList<>();
        for(int i=0;i<offsets.size();i++){
            double remaining=offsets.get(i)-closest.along;
            Map<String,Object> row=new LinkedHashMap<>();
            row.put("name",profile.stops.get(i).name);
            row.put("state",remaining < -50?"passed":Math.abs(remaining)<=50?"near":"upcoming");
            row.put("remaining_m",Math.max(0,Math.round(remaining)));
            // Do not invent ETA when no usable speed exists. 30 seconds per intermediate stop.
            if(remaining>=-50 && Double.isFinite(speedKmh)&&speedKmh>=5)
                row.put("eta_min",Math.round(Math.max(0,remaining)/(speedKmh*1000/60)+Math.max(0,i-previous-1)*0.5));
            stops.add(row);
        }
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("status","matched");out.put("offset_m",Math.round(closest.offset));
        out.put("covered_m",Math.round(closest.along));out.put("remaining_m",Math.round(Math.max(0,before-closest.along)));
        out.put("previous_stop",profile.stops.get(previous).name);out.put("from_previous_m",Math.max(0,Math.round(closest.along-offsets.get(previous))));
        out.put("percent",Math.round(100*closest.along/Math.max(1,before)));out.put("stops",stops);
        return out;
    }
}
