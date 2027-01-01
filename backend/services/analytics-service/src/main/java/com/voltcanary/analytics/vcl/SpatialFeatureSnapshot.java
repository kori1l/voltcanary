package com.voltcanary.analytics.vcl;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclCircleGeometryPolicy;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Owner-issued immutable local geometry revisions. This is not an HTTP/model input or an access grant. */
public final class SpatialFeatureSnapshot {

    private static final int MAX_CIRCLES = 128;
    private static final int MAX_RADIUS_PRECISION = 38;
    private static final String SNAPSHOT_PROFILE = "spatial-circle-snapshot-1";

    public record Point(double longitude, double latitude) {
        public Point {
            if (
                !Double.isFinite(longitude) ||
                !Double.isFinite(latitude) ||
                longitude < -VclCircleGeometryPolicy.MAX_LONGITUDE ||
                longitude > VclCircleGeometryPolicy.MAX_LONGITUDE ||
                latitude < -VclCircleGeometryPolicy.MAX_LATITUDE ||
                latitude > VclCircleGeometryPolicy.MAX_LATITUDE
            ) {
                throw new IllegalArgumentException("Invalid WGS84 point");
            }
        }
    }

    public record Circle(UUID id, long revision, Point centre, BigDecimal radiusMetres) {
        public Circle {
            Objects.requireNonNull(id);
            Objects.requireNonNull(centre);
            Objects.requireNonNull(radiusMetres);
            if (
                revision < 1 ||
                radiusMetres.signum() <= 0 ||
                radiusMetres.compareTo(VclCircleGeometryPolicy.MAX_RADIUS_METRES) > 0 ||
                radiusMetres.precision() > MAX_RADIUS_PRECISION ||
                Math.max(radiusMetres.scale(), 0) >
                    VclCircleGeometryPolicy.MAX_RADIUS_DECIMAL_PLACES
            ) {
                throw new IllegalArgumentException("Invalid circle revision");
            }
            radiusMetres = radiusMetres.stripTrailingZeros();
        }

        @Override
        public String toString() {
            return "Circle[id=" + id + ", revision=" + revision + "]";
        }
    }

    private final String scopeDigest;
    private final Map<UUID, Circle> circles;
    private final String digest;

    public SpatialFeatureSnapshot(String scopeDigest, Map<UUID, Circle> circles) {
        if (
            scopeDigest == null ||
            !scopeDigest.matches("[0-9a-f]{64}") ||
            circles.size() > MAX_CIRCLES
        ) {
            throw new IllegalArgumentException("Invalid spatial snapshot");
        }
        this.scopeDigest = scopeDigest;
        this.circles = Map.copyOf(circles);
        this.circles.forEach((id, circle) -> {
            if (!id.equals(circle.id())) {
                throw new IllegalArgumentException("Spatial identity mismatch");
            }
        });
        var json = JsonNodeFactory.instance
            .objectNode()
            .put("version", SNAPSHOT_PROFILE)
            .put("scopeDigest", scopeDigest);
        var features = json.putArray("features");
        this.circles
            .entrySet()
            .stream()
            .sorted(Map.Entry.comparingByKey(Comparator.comparing(UUID::toString)))
            .forEach(entry -> {
                var circle = entry.getValue();
                var feature = features
                    .addObject()
                    .put("id", circle.id().toString())
                    .put("revision", Long.toString(circle.revision()))
                    .put("shape", "CIRCLE")
                    .put("radiusMetres", circle.radiusMetres().toPlainString());
                feature
                    .putObject("centre")
                    .put("longitude", circle.centre().longitude())
                    .put("latitude", circle.centre().latitude());
            });
        digest = VclCanonical.sha256(VclCanonical.encode(json));
    }

    public String scopeDigest() {
        return scopeDigest;
    }

    public Map<UUID, Circle> circles() {
        return circles;
    }

    public String digest() {
        return digest;
    }

    @Override
    public String toString() {
        return "SpatialFeatureSnapshot[digest=" + digest + "]";
    }
}
