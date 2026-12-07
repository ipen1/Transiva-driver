package com.transiva.app;

import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.MapView;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.LatLngBounds;
import com.google.android.gms.maps.model.Marker;

final class DriverTripMapOverview {
    private DriverTripMapOverview() {}

    static void fit(DriverTripActivity host){
        if(host.googleMap==null||host.tripSliding||host.tripCameraBrowsing||host.tripCameraFollowing) return;
        try{
            final com.google.android.gms.maps.GoogleMap fittedMap=host.googleMap;final MapView fittedView=host.mapView;
            LatLngBounds.Builder b=new LatLngBounds.Builder(); int n=0;
            if(host.pickupMarker!=null){b.include(host.pickupMarker.getPosition());n++;}
            if(host.deliveryMarker!=null){b.include(host.deliveryMarker.getPosition());n++;}
            for(Marker m:host.waypointMarkers){ if(m!=null){b.include(m.getPosition());n++;} }
            if(host.driverMarker!=null){b.include(host.driverMarker.getPosition());n++;}
            for(LatLng p:host.parseRoutePoints(host.pendingPickupRoutePoints)){b.include(p);n++;}
            for(LatLng p:host.parseRoutePoints(host.pendingDeliveryRoutePoints)){b.include(p);n++;}
            if(n>=2) host.mapView.post(() -> { if(host.googleMap!=fittedMap||host.mapView!=fittedView||host.tripSliding||host.tripCameraBrowsing||host.tripCameraFollowing||host.isFinishing()||host.isDestroyed())return;try{ host.googleMap.animateCamera(CameraUpdateFactory.newLatLngBounds(b.build(), host.dp(42))); }catch(Exception ignored){ TransivaDiagnostics.error(host,"order","NON_FATAL_EXCEPTION",ignored); } });
            else if(n==1){ LatLng x=host.driverMarker!=null?host.driverMarker.getPosition():(host.pickupMarker!=null?host.pickupMarker.getPosition():host.deliveryMarker.getPosition()); host.googleMap.moveCamera(CameraUpdateFactory.newLatLngZoom(x,15f)); }
        }catch(Exception ignored){ TransivaDiagnostics.error(host,"order","NON_FATAL_EXCEPTION",ignored); }
    }
}
