package app.dispofold.plugins.sp5.port;

import java.util.List;
import java.util.function.BiFunction;

/** The derivation per post fails until closed, as an unexpected error would (for the tests of the plugin too). */
public final class PostMinimaFailure implements AutoCloseable {

    private final BiFunction<List<int[]>, List<List<List<int[]>>>, List<int[]>> derivation = Sp5Import.postMinima;

    public PostMinimaFailure() {
        Sp5Import.postMinima = (profile, days) -> {
            throw new IllegalStateException("forced");
        };
    }

    @Override
    public void close() {
        Sp5Import.postMinima = derivation;
    }
}
