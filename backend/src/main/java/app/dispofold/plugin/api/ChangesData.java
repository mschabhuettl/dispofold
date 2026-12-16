package app.dispofold.plugin.api;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.interceptor.InterceptorBinding;

/**
 * On a resource of a plugin whose requests may change data (through {@link PluginHost}): each such request holds the
 * program's lock against a restore from its first read to its last write, as the program's own resources do. Reads
 * ({@code @GET}) go without it.
 */
@InterceptorBinding
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface ChangesData {
}
