package app.dispofold.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import app.dispofold.model.ConstraintHit;

/** The hits a viewer gets: no fairness loads and no compensatory rest balance. */
class ViewerHitsTest {

    static ConstraintHit fairness(String id) {
        return new ConstraintHit(id, "SOFT", null, -40, "hit." + id,
                Map.of("count", 5, "history", 9, "load", 1200, "mean", 800));
    }

    @Test
    void viewersGetNoFairnessLoadsAndNoBalance() {
        List<ConstraintHit> hits = PlanResource.viewerHits(List.of(fairness("fairNights"), fairness("fairWeekends"),
                fairness("fairHolidays"), fairness("fairUnpopular"),
                new ConstraintHit("compRestBalance", "HARD", null, -1, "hit.compRestBalance",
                        Map.of("planned", 3, "balance", 2))));

        assertThat(hits).extracting(ConstraintHit::constraintId).containsExactly("compRestBalance");
        assertThat(hits.get(0).params()).containsOnlyKeys("planned");
    }
}
