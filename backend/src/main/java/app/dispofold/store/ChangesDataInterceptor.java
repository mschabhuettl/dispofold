package app.dispofold.store;

import jakarta.annotation.Priority;
import jakarta.interceptor.Interceptor;

import app.dispofold.plugin.api.ChangesData;

/** {@link WritesInterceptor} for the resources of plugins, which say {@link ChangesData} (they cannot see {@link Writes}). */
@ChangesData
@Interceptor
@Priority(Interceptor.Priority.APPLICATION)
public class ChangesDataInterceptor extends WritesInterceptor {
}
