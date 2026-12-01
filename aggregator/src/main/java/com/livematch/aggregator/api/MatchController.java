package com.livematch.aggregator.api;

import com.livematch.aggregator.query.MatchQueryService;
import com.livematch.aggregator.query.MatchViews.Commentary;
import com.livematch.aggregator.query.MatchViews.MatchDetail;
import com.livematch.aggregator.query.MatchViews.MatchList;
import com.livematch.aggregator.query.MatchViews.ProviderStates;
import com.livematch.aggregator.query.MatchViews.ScoreDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The client-facing read API. An unknown match id is answered with {@code 404}. */
@RestController
@RequestMapping("/matches")
public class MatchController {

    private final MatchQueryService queries;

    public MatchController(MatchQueryService queries) {
        this.queries = queries;
    }

    @GetMapping
    public MatchList listMatches() {
        return queries.listMatches();
    }

    @GetMapping("/{matchId}")
    public MatchDetail match(@PathVariable String matchId) {
        return queries.match(matchId);
    }

    @GetMapping("/{matchId}/score")
    public ScoreDetail score(@PathVariable String matchId) {
        return queries.score(matchId);
    }

    @GetMapping("/{matchId}/commentary")
    public Commentary commentary(@PathVariable String matchId) {
        return queries.commentary(matchId);
    }

    /**
     * Diagnostics, not part of the suggested API: what each provider has stored for the match,
     * which provider is being served, and how the latest polls went.
     */
    @GetMapping("/{matchId}/providers")
    public ProviderStates providers(@PathVariable String matchId) {
        return queries.providers(matchId);
    }
}
