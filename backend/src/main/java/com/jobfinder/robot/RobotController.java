package com.jobfinder.robot;

import com.jobfinder.robot.RobotDtos.RobotRequest;
import com.jobfinder.robot.RobotDtos.RobotResponse;
import com.jobfinder.robot.RobotDtos.StatusRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/robots")
public class RobotController {

    private final RobotService service;

    public RobotController(RobotService service) {
        this.service = service;
    }

    @GetMapping
    public List<RobotResponse> list(Authentication auth) {
        return service.list(auth.getName());
    }

    @GetMapping("/{id}")
    public RobotResponse get(Authentication auth, @PathVariable Long id) {
        return service.get(auth.getName(), id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RobotResponse create(Authentication auth, @Valid @RequestBody RobotRequest req) {
        return service.create(auth.getName(), req);
    }

    @PutMapping("/{id}")
    public RobotResponse update(Authentication auth, @PathVariable Long id, @Valid @RequestBody RobotRequest req) {
        return service.update(auth.getName(), id, req);
    }

    @PatchMapping("/{id}/status")
    public RobotResponse status(Authentication auth, @PathVariable Long id, @Valid @RequestBody StatusRequest req) {
        return service.setActive(auth.getName(), id, req.active());
    }

    @PostMapping("/{id}/duplicate")
    @ResponseStatus(HttpStatus.CREATED)
    public RobotResponse duplicate(Authentication auth, @PathVariable Long id) {
        return service.duplicate(auth.getName(), id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(Authentication auth, @PathVariable Long id) {
        service.delete(auth.getName(), id);
    }
}
