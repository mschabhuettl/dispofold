package app.dispofold.plugins.sp5;

import java.util.Map;

import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

import app.dispofold.plugin.api.PluginErrors;
import app.dispofold.plugins.sp5.port.PyRe;

/** A mapping pattern over its step budget, on the mapping pages as in the import: the error with its text. */
@Provider
public class PatternBudgetMapper implements ExceptionMapper<PyRe.TooComplex> {

    @Override
    public Response toResponse(PyRe.TooComplex e) {
        return PluginErrors.error(Status.BAD_REQUEST, "plugin.sp5.failed", Map.of(), e.getMessage()).getResponse();
    }
}
