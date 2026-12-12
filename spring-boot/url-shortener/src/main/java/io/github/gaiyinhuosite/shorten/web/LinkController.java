package io.github.gaiyinhuosite.shorten.web;

import io.github.gaiyinhuosite.shorten.service.LinkService;
import io.github.gaiyinhuosite.shorten.service.StatsService;
import io.github.gaiyinhuosite.shorten.web.dto.CreateLinkRequest;
import io.github.gaiyinhuosite.shorten.web.dto.LinkResponse;
import io.github.gaiyinhuosite.shorten.web.dto.LinkStatsResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/links")
public class LinkController {

    private final LinkService links;
    private final StatsService statsService;

    public LinkController(LinkService links, StatsService statsService) {
        this.links = links;
        this.statsService = statsService;
    }

    @PostMapping
    public ResponseEntity<LinkResponse> create(@Valid @RequestBody CreateLinkRequest request, HttpServletRequest http) {
        LinkResponse body = links.create(request, http.getRemoteAddr());
        return ResponseEntity.created(URI.create(body.shortUrl())).body(body);
    }

    @GetMapping("/{code:[0-9A-Za-z]+}/stats")
    public LinkStatsResponse stats(@PathVariable String code) {
        return statsService.stats(code);
    }

    @DeleteMapping("/{code:[0-9A-Za-z]+}")
    public ResponseEntity<Void> delete(@PathVariable String code) {
        links.delete(code);
        return ResponseEntity.noContent().build();
    }
}
