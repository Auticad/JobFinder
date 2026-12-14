package com.jobfinder.geo;

public final class GeoDtos {
    private GeoDtos() {}

    public record CountryDto(String code, String name) {
        public static CountryDto from(Country c) { return c == null ? null : new CountryDto(c.getCode(), c.getName()); }
    }

    public record RegionDto(Integer id, String name) {
        public static RegionDto from(Region r) { return r == null ? null : new RegionDto(r.getId(), r.getName()); }
    }

    public record ProvinceDto(Integer id, String code, String name) {
        public static ProvinceDto from(Province p) { return p == null ? null : new ProvinceDto(p.getId(), p.getCode(), p.getName()); }
    }
}
