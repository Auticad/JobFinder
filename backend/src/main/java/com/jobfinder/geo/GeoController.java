package com.jobfinder.geo;

import com.jobfinder.geo.GeoDtos.CountryDto;
import com.jobfinder.geo.GeoDtos.ProvinceDto;
import com.jobfinder.geo.GeoDtos.RegionDto;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/geo")
public class GeoController {

    private final CountryRepository countries;
    private final RegionRepository regions;
    private final ProvinceRepository provinces;

    public GeoController(CountryRepository countries, RegionRepository regions, ProvinceRepository provinces) {
        this.countries = countries;
        this.regions = regions;
        this.provinces = provinces;
    }

    @GetMapping("/countries")
    public List<CountryDto> countries() {
        return countries.findAllByOrderBySortOrderAscNameAsc().stream().map(CountryDto::from).toList();
    }

    @GetMapping("/countries/{code}/regions")
    public List<RegionDto> regions(@PathVariable String code) {
        return regions.findByCountryCodeOrderByNameAsc(code.toUpperCase()).stream().map(RegionDto::from).toList();
    }

    @GetMapping("/regions/{id}/provinces")
    public List<ProvinceDto> provinces(@PathVariable Integer id) {
        return provinces.findByRegionIdOrderByNameAsc(id).stream().map(ProvinceDto::from).toList();
    }
}
