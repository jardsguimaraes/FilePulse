package br.com.jards.filepulse.integration;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import br.com.jards.filepulse.batch.service.JobService;
import br.com.jards.filepulse.watcher.config.ArmazenamentoArquivoProperties;

@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
@Testcontainers
public class CargaLogicaConciliacaoIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    private static final String ID_CARGA = "CAIXA-20261201-999003";

    @TempDir
    Path tempDir;

    @Autowired
    private ArmazenamentoArquivoProperties fileStorageProperties;

    @Autowired
    private JobService jobService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Path processingDirectory;
    private Path processedDirectory;

    @BeforeEach
    void setUpDirectories() throws IOException {

        processingDirectory = createDirectory("processamento");
        processedDirectory = createDirectory("processados");

        fileStorageProperties.setDiretorioEntrada(
                createDirectory("entrada").toString());

        fileStorageProperties.setDiretorioProcessamento(
                processingDirectory.toString());

        fileStorageProperties.setDiretorioProcessados(
                processedDirectory.toString());

        fileStorageProperties.setDiretorioErro(
                createDirectory("erro").toString());

        fileStorageProperties.setDiretorioRejeitados(
                createDirectory("rejeitados").toString());
    }

    @Test
    void deveConcluirCargaAposProcessamentoComplementar()
            throws IOException {

        var original = criarCsv(
                "original.csv",
                "ORIGINAL",
                1,
                1);

        assertTrue(jobService.iniciar(
                original,
                "hash-original-conciliacao"));

        assertEquals("INCOMPLETA", buscarStatusCarga());
        assertEquals(1, contarRegistrosPersistidos());

        assertTrue(Files.exists(
                processedDirectory.resolve("original.csv")));

        var complementar = criarCsv(
                "complementar.csv",
                "COMPLEMENTAR",
                2,
                3);

        assertTrue(jobService.iniciar(
                complementar,
                "hash-complementar-conciliacao"));

        assertEquals("CONCLUIDA", buscarStatusCarga());
        assertEquals(3, contarRegistrosPersistidos());

        assertTrue(Files.exists(
                processedDirectory.resolve("complementar.csv")));
    }

    private String buscarStatusCarga() {

        return jdbcTemplate.queryForObject("""
                SELECT status
                FROM logical_load
                WHERE load_identifier = ?
                """,
                String.class,
                ID_CARGA);
    }

    private Integer contarRegistrosPersistidos() {

        return jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM customer c
                INNER JOIN logical_load l
                    ON l.id = c.logical_load_id
                WHERE l.load_identifier = ?
                """,
                Integer.class,
                ID_CARGA);
    }

    private Path createDirectory(String name)
            throws IOException {

        return Files.createDirectories(tempDir.resolve(name));
    }

    private Path criarCsv(
            String nomeArquivo,
            String tipoArquivo,
            int registroInicial,
            int registroFinal) throws IOException {

        var content = new StringBuilder();

        content.append("idCarga|")
                .append(ID_CARGA)
                .append("\n");

        content.append("tipoArquivo|")
                .append(tipoArquivo)
                .append("\n");

        content.append("totalRegistros|3\n");

        content.append(
                "id_registro|nome|cpf|agencia|conta|valor|mes_referencia\n");

        for (int i = registroInicial; i <= registroFinal; i++) {

            content.append(
                    "REG-%06d|Cliente %d|52998224725|0001|%06d|100.00|11/26%n"
                            .formatted(i, i, i));
        }

        return Files.writeString(
                processingDirectory.resolve(nomeArquivo),
                content.toString());
    }
}