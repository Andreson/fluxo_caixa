package br.com.fluxocaixa.consolidation;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.utility.MountableFile;

/** RabbitMQ com a topologia, os usuários e as permissões de infra/. Todas as senhas são "teste". */
final class RabbitDeTeste {

    static final GenericContainer<?> CONTAINER = new GenericContainer<>("rabbitmq:4.1-management-alpine")
            .withExposedPorts(5672)
            .withCopyFileToContainer(MountableFile.forHostPath(infra("rabbitmq.conf")),
                    "/etc/rabbitmq/conf.d/20-definicoes.conf")
            .withCopyToContainer(Transferable.of(definicoes()), "/etc/rabbitmq/definitions.json")
            // rabbitmq-diagnostics cedo demais criaria o cookie do Erlang com o dono errado.
            .waitingFor(Wait.forLogMessage(".*Server startup complete.*", 1));

    static {
        CONTAINER.start();
    }

    private RabbitDeTeste() {}

    /** Os serviços não podem ler a DLQ nem publicar direto na fila; o teste usa o administrador. */
    static RabbitTemplate admin() {
        CachingConnectionFactory conexao = new CachingConnectionFactory(CONTAINER.getHost(), porta());
        conexao.setUsername("admin");
        conexao.setPassword("teste");
        return new RabbitTemplate(conexao);
    }

    static int porta() {
        return CONTAINER.getMappedPort(5672);
    }

    /** Congela o contêiner, mantendo a porta: a conexão existe, mas nada responde. */
    static void pausar(GenericContainer<?> container) {
        container.getDockerClient().pauseContainerCmd(container.getContainerId()).exec();
    }

    static void retomar(GenericContainer<?> container) {
        container.getDockerClient().unpauseContainerCmd(container.getContainerId()).exec();
    }

    private static Path infra(String arquivo) {
        return Path.of(System.getProperty("raiz.projeto"), "infra/rabbitmq", arquivo);
    }

    private static String definicoes() {
        try {
            return Files.readString(infra("definitions.json")).replaceAll("__[A-Z_]+__", "teste");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
