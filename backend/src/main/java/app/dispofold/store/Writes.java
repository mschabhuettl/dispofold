package app.dispofold.store;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.interceptor.InterceptorBinding;

/**
 * A request that may change data: it holds the store's shared lock (see {@link Store#writing}) from its first read
 * to its last write, so that a restore never lands between them. Reads ({@code @GET}) go without it, unless the
 * annotation is on the method itself: a read that also writes, like an export that notes it was issued.
 */
@InterceptorBinding
@Retention(RetentionPolicy.RUNTIME)
@Target({ ElementType.TYPE, ElementType.METHOD })
public @interface Writes {
}
