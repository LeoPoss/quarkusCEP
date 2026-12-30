package de.ur.service;

import com.espertech.esper.common.client.EPCompiled;
import com.espertech.esper.common.client.configuration.Configuration;
import com.espertech.esper.common.client.util.NameAccessModifier;
import com.espertech.esper.compiler.client.CompilerArguments;
import com.espertech.esper.compiler.client.EPCompileException;
import com.espertech.esper.compiler.client.EPCompiler;
import com.espertech.esper.compiler.client.EPCompilerProvider;
import com.espertech.esper.runtime.client.*;
import de.ur.model.GenericEvent;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import lombok.extern.slf4j.Slf4j;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

@ApplicationScoped
@Slf4j
public class EsperService {
    private EPRuntime runtime;
    private final EPCompiler compiler = EPCompilerProvider.getCompiler();
    private final Queue<String> retired = new ConcurrentLinkedQueue<>();
    private final ReentrantReadWriteLock eventLock = new ReentrantReadWriteLock();
    private final AtomicLong version = new AtomicLong();

    void onStart(@Observes StartupEvent event) {
        log.info("Initializing Esper service");
        Configuration configuration = new Configuration();

        configureEventTypes(configuration);

        runtime = EPRuntimeProvider.getDefaultRuntime(configuration);
        log.info("Esper runtime initialized");
    }

    void onStop(@Observes ShutdownEvent event) {
        log.info("Destroying Esper runtime");
        if (runtime != null) {
            runtime.destroy();
        }
    }

    private void configureEventTypes(Configuration configuration) {
        configuration.getCommon().addEventType(GenericEvent.class);
    }


    public EPStatement deployStatements(String name, String query, UpdateListener... listeners) {
        try {
            CompilerArguments args = new CompilerArguments();
            args.getPath().add(runtime.getRuntimePath());

            args.getOptions()
                    .setAccessModifierEventType(env -> NameAccessModifier.PUBLIC);
            EPCompiled compiled = compiler.compile("@name('" + name + "') " + query, args);

            Lock lock = runtime.getRuntimeInstanceWideLock().writeLock();
            lock.lock();
            try {
                EPStatement statement = runtime.getDeploymentService()
                        .deploy(compiled).getStatements()[0];
                for (UpdateListener listener : listeners) {
                    statement.addListener(listener);
                }
                return statement;
            } finally {
                lock.unlock();
            }
        } catch (EPCompileException | EPDeployException ex) {
            // Statements are generated from request data, so this is a bad request
            throw new IllegalArgumentException("Invalid EPL: " + ex.getMessage(), ex);
        }
    }

    public String[] getDeploymentIds() {
        return runtime.getDeploymentService().getDeployments();
    }

    public void sendEvent(Object event) {
        eventLock.readLock().lock();
        try {
            if (runtime == null) {
                return;
            }
            runtime.getEventService().sendEventBean(event, event.getClass().getSimpleName());
        } finally {
            eventLock.readLock().unlock();
        }
        undeployRetired();
        markChanged();
    }

    public void markChanged() {
        version.incrementAndGet();
    }

    public long getVersion() {
        return version.get();
    }

    public void undeploy(String deploymentId) {
        try {
            runtime.getDeploymentService().undeploy(deploymentId);
        } catch (EPUndeployException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Silences a deployment at once and undeploys it once no event is in flight. Safe to call from a listener:
     * undeploying while an event is processed drops events that other statements derived from it.
     */
    public void retire(String deploymentId) {
        EPDeployment deployment = runtime.getDeploymentService().getDeployment(deploymentId);
        if (deployment == null) {
            return;
        }
        for (EPStatement statement : deployment.getStatements()) {
            statement.removeAllListeners();
        }
        retired.add(deploymentId);
    }

    private void undeployRetired() {
        // A listener that sends events still holds the read lock; the outer sendEvent undeploys
        if (retired.isEmpty() || eventLock.getReadHoldCount() > 0) {
            return;
        }
        eventLock.writeLock().lock();
        try {
            String deploymentId;
            while ((deploymentId = retired.poll()) != null) {
                try {
                    runtime.getDeploymentService().undeploy(deploymentId);
                } catch (EPUndeployException | RuntimeException e) {
                    // Retired twice, or the runtime was reset meanwhile
                    log.debug("Skipped undeploy of {}: {}", deploymentId, e.getMessage());
                }
            }
        } finally {
            eventLock.writeLock().unlock();
        }
    }

    public void reset() {
        eventLock.writeLock().lock();
        try {
            if (runtime != null) {
                runtime.destroy();
            }
            retired.clear();

            Configuration configuration = new Configuration();
            configureEventTypes(configuration);
            runtime = EPRuntimeProvider.getDefaultRuntime(configuration);
        } finally {
            eventLock.writeLock().unlock();
        }
        log.info("Esper runtime has been reset and reinitialized");
    }
}
