package br.com.fluxocaixa.reports;

import java.nio.file.Path;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;

/** MongoDB em replica set, com os usuários e as permissões de infra/. Todas as senhas são "teste". */
public final class MongoDeTeste {

    private static final String SCRIPT = "/docker-entrypoint-initdb.d/init-replica-usuarios.sh";

    public static final GenericContainer<?> CONTAINER = new GenericContainer<>("mongo:8.0")
            .withExposedPorts(27017)
            .withCreateContainerCmdModifier(c -> c.withHostName("mongo").withEntrypoint("bash", "-c", """
                    openssl rand -base64 756 > /data/configdb/chave
                    chmod 400 /data/configdb/chave && chown mongodb:mongodb /data/configdb/chave
                    exec docker-entrypoint.sh mongod --replSet rs0 --keyFile /data/configdb/chave --bind_ip_all"""))
            .withEnv("MONGO_INITDB_ROOT_USERNAME", "root")
            .withEnv("MONGO_INITDB_ROOT_PASSWORD", "teste")
            .withEnv("CONSOLIDATION_MONGO_PASSWORD", "teste")
            .withEnv("REPORTS_MONGO_PASSWORD", "teste")
            .withCopyFileToContainer(MountableFile.forHostPath(
                    Path.of(System.getProperty("raiz.projeto"), "infra/mongo/init-replica-usuarios.sh"), 0755), SCRIPT)
            .waitingFor(Wait.forSuccessfulCommand("bash " + SCRIPT + " replica"));

    static {
        CONTAINER.start();
    }

    private MongoDeTeste() {}

    public static String uri(String usuario) {
        return ("mongodb://%s:teste@%s:%d/fluxo_caixa?directConnection=true&serverSelectionTimeoutMS=2000"
                + "&connectTimeoutMS=2000&socketTimeoutMS=3000")
                .formatted(usuario, CONTAINER.getHost(), CONTAINER.getMappedPort(27017));
    }
}
