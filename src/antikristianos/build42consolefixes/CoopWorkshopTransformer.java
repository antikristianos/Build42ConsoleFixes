package antikristianos.build42consolefixes;

import java.io.File;
import java.lang.instrument.Instrumentation;
import java.net.URI;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.asm.Advice;
import static net.bytebuddy.matcher.ElementMatchers.*;

/** Registered before GameServer.main and therefore before Workshop installation/mod discovery. */
public final class CoopWorkshopTransformer {
    private static final String SCANNER = "zombie.scripting.ScriptManager";
    private static final String INSTALLER = "zombie.network.GameServerWorkshopItems";
    private static final AtomicBoolean scanReported = new AtomicBoolean();
    private static final AtomicBoolean correctionReported = new AtomicBoolean();

    private CoopWorkshopTransformer() {}
    public static void install(Instrumentation instrumentation) throws ClassNotFoundException {
        var installerInstalled = new AtomicBoolean();
        var scannerInstalled = new AtomicBoolean();
        var scan = named("searchFolders").and(isMethod()).and(not(isStatic()))
                .and(returns(void.class)).and(takesArguments(URI.class, File.class, List.class));
        // A server-side class may already have been linked while loading another mod.
        // Cover that case as well as future retransforms by the regular patch engine.
        new AgentBuilder.Default().disableClassFormatChanges()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Compound(
                        AgentBuilder.Listener.StreamWriting.toSystemError().withErrorsOnly(),
                        new AgentBuilder.Listener.Adapter() {
                            @Override public void onTransformation(net.bytebuddy.description.type.TypeDescription type,
                                    ClassLoader loader, net.bytebuddy.utility.JavaModule module, boolean loaded,
                                    net.bytebuddy.dynamic.DynamicType dynamicType) {
                                if (loader != ClassLoader.getSystemClassLoader()) return;
                                if (INSTALLER.equals(type.getName())) installerInstalled.set(true);
                                if (SCANNER.equals(type.getName())) scannerInstalled.set(true);
                            }
                        }))
                .type(named(SCANNER), isSystemClassLoader())
                .transform((builder, type, loader, module, domain) -> {
                    if (type.getDeclaredMethods().filter(scan).size() != 1)
                        throw new IllegalStateException("Unsupported Coop script scanner signature");
                    return builder.visit(Advice.to(ScriptAdvice.class).on(scan));
                })
                .type(named(INSTALLER), isSystemClassLoader())
                .transform((builder, type, loader, module, domain) -> builder.visit(
                        Advice.to(InstallAdvice.class).on(named("Install").and(isStatic())
                                .and(returns(boolean.class)).and(takesArguments(1))
                                .and(takesArgument(0, isSubTypeOf(List.class))))))
                .installOn(instrumentation);
        // Resolve without running any ScriptManager static initialization in premain.
        Class.forName(SCANNER, false, ClassLoader.getSystemClassLoader());
        if (!scannerInstalled.get()) throw new IllegalStateException("Early Coop script scanner hook was not installed");
        Class<?> target = Class.forName(INSTALLER, false, ClassLoader.getSystemClassLoader());
        long matches = java.util.Arrays.stream(target.getDeclaredMethods()).filter(method ->
                method.getName().equals("Install") && java.lang.reflect.Modifier.isStatic(method.getModifiers())
                && method.getReturnType() == boolean.class && method.getParameterCount() == 1
                && List.class.isAssignableFrom(method.getParameterTypes()[0])).count();
        if (matches != 1) throw new IllegalStateException("Unsupported Coop Workshop installer signature");
        if (!installerInstalled.get()) throw new IllegalStateException("Early Coop Workshop hook was not installed");
    }

    public static final class ScriptAdvice {
        @Advice.OnMethodEnter
        public static void enter(@Advice.Argument(0) URI base, @Advice.Argument(value = 1, readOnly = false) File path) {
            // Vanilla recurses from media/scripts using the corrected directory.
            if (path != null && "scripts".equalsIgnoreCase(path.getName()))
                path = CoopWorkshopTransformer.alignCoopScripts(base, path);
        }
    }

    public static File alignCoopScripts(URI base, File path) {
        if (!CoopWorkshopHost.enabled()) return path;
        if (scanReported.compareAndSet(false, true))
            System.out.println("[Build42ConsoleFixes] Coop script scanner active");
        File aligned = ScriptScanPath.alignWithBase(base, path);
        if (aligned != path && correctionReported.compareAndSet(false, true))
            System.out.println("[Build42ConsoleFixes] Coop script junction corrected");
        return aligned;
    }

    public static final class InstallAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        public static Boolean enter(@Advice.Argument(0) List<Long> ids) {
            return CoopWorkshopHost.enabled() ? CoopWorkshopHost.install(ids) : null;
        }
        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Boolean result, @Advice.Return(readOnly = false) boolean returned) {
            if (result != null) returned = result;
        }
    }
}
