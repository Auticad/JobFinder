package com.jobfinder.engine;

import com.jobfinder.engine.RunDtos.AdResponse;
import com.jobfinder.engine.RunDtos.RunResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/robots/{robotId}")
public class RobotRunController {

    private final RobotRunService service;

    public RobotRunController(RobotRunService service) {
        this.service = service;
    }

    @PostMapping("/runs")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public RunResponse run(Authentication auth, @PathVariable long robotId) {
        return service.startManual(auth.getName(), robotId);
    }

    @GetMapping("/runs")
    public List<RunResponse> runs(Authentication auth, @PathVariable long robotId) {
        return service.list(auth.getName(), robotId);
    }

    @GetMapping("/runs/{runId}")
    public RunResponse runDetail(Authentication auth, @PathVariable long robotId, @PathVariable long runId) {
        return service.get(auth.getName(), robotId, runId);
    }

    @GetMapping("/ads")
    public List<AdResponse> ads(Authentication auth, @PathVariable long robotId,
                                @RequestParam(defaultValue = "50") int limit) {
        return service.latestAds(auth.getName(), robotId, limit);
    }
}
