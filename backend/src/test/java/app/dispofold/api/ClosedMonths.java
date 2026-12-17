package app.dispofold.api;

import static io.restassured.RestAssured.given;

import java.util.Comparator;

import app.dispofold.model.Plan;
import app.dispofold.model.PlanStatus;
import app.dispofold.store.Store;

/**
 * Test classes share one database: a month another test closed stays closed, its closing entries count in the
 * history of every later month (its fingerprint), and its people are kept at an import that leaves them out. A test
 * that needs no closed month reopens them first.
 */
public final class ClosedMonths {

    private ClosedMonths() {
    }

    /** Reopens every closed month through the API, the latest first (a closed next month must be reopened first). */
    public static void reopenAll(Store store) {
        store.plans().stream().map(Store.StoredPlan::plan).filter(p -> p.status() == PlanStatus.CLOSED)
                .map(Plan::month).sorted(Comparator.reverseOrder())
                .forEach(month -> given().post("/api/plans/" + month + "/reopen").then().statusCode(200));
    }
}
