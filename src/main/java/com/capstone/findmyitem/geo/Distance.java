package com.capstone.findmyitem.geo;

public final class Distance {
    private Distance() {}

    public static int meters(double lat1, double lng1, double lat2, double lng2) {
        double dy = Math.sin(Math.toRadians(lat2 - lat1) / 2);
        double dx = Math.sin(Math.toRadians(lng2 - lng1) / 2);
        double a = dy * dy + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * dx * dx;
        return (int) Math.round(12742000 * Math.asin(Math.sqrt(Math.min(1, Math.max(0, a)))));
    }
}
