package app.dispofold.store;

import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;
import jakarta.ws.rs.GET;

/**
 * Holds the store's shared lock around a request that may change data ({@link Writes}); reads go through, except those
 * with {@link Writes} on the method.
 */
@Writes
@Interceptor
@Priority(Interceptor.Priority.APPLICATION)
public class WritesInterceptor {

    @Inject
    Store store;

    @AroundInvoke
    Object around(InvocationContext context) throws Exception {
        // a read on a writing resource goes through, unless it writes too and says so on the method
        if (context.getMethod().isAnnotationPresent(GET.class) && !context.getMethod().isAnnotationPresent(Writes.class)) {
            return context.proceed();
        }
        Exception[] failure = new Exception[1];
        Object result = store.writing(() -> {
            try {
                return context.proceed();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                failure[0] = e;
                return null;
            }
        });
        if (failure[0] != null) {
            throw failure[0];
        }
        return result;
    }
}
