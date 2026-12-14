package app.dispofold.api;

import java.util.Set;

import io.quarkus.test.junit.QuarkusTestProfile;

import app.dispofold.store.HookedStore;

/** {@link FakeFacadeProfile} with {@link HookedStore}. */
public class HookedStoreProfile implements QuarkusTestProfile {

    @Override
    public Set<Class<?>> getEnabledAlternatives() {
        return Set.of(FakePlanningFacade.class, HookedStore.class);
    }
}
