package br.com.jards.filepulse.watcher;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import br.com.jards.filepulse.batch.reader.LeitorMetadadosArquivoCsv;
import br.com.jards.filepulse.batch.service.EstabilidadeArquivoService;
import br.com.jards.filepulse.batch.service.IdempotenciaArquivoService;
import br.com.jards.filepulse.batch.service.JobService;
import br.com.jards.filepulse.batch.service.MovimentacaoArquivoService;
import br.com.jards.filepulse.batch.service.ValidacaoArquivoService;
import br.com.jards.filepulse.watcher.enums.MotivoRejeicaoArquivo;
import br.com.jards.filepulse.watcher.model.ResultadoIdempotenciaArquivo;
import br.com.jards.filepulse.watcher.service.RejeicaoArquivoService;

class ManipuladorEventoArquivoTest {

    private static final String CABECALHO_VALIDO = "id_registro|nome|cpf|agencia|conta|valor|mes_referencia";

    private static final String HASH_ARQUIVO = "a".repeat(64);

    @TempDir
    Path diretorioTemporario;

    private ValidacaoArquivoService validacaoArquivoService;
    private MovimentacaoArquivoService movimentacaoArquivoService;
    private JobService jobService;
    private IdempotenciaArquivoService idempotenciaArquivoService;
    private EstabilidadeArquivoService estabilidadeArquivoService;
    private RejeicaoArquivoService rejeicaoArquivoService;
    private LeitorMetadadosArquivoCsv leitorMetadadosArquivoCsv;

    private ManipuladorEventoArquivo manipulador;

    @BeforeEach
    void configurar() {

        validacaoArquivoService = mock(ValidacaoArquivoService.class);
        movimentacaoArquivoService = mock(MovimentacaoArquivoService.class);
        jobService = mock(JobService.class);
        idempotenciaArquivoService = mock(IdempotenciaArquivoService.class);
        estabilidadeArquivoService = mock(EstabilidadeArquivoService.class);
        rejeicaoArquivoService = mock(RejeicaoArquivoService.class);

        leitorMetadadosArquivoCsv = new LeitorMetadadosArquivoCsv();

        manipulador = new ManipuladorEventoArquivo(
                validacaoArquivoService,
                movimentacaoArquivoService,
                jobService,
                idempotenciaArquivoService,
                estabilidadeArquivoService,
                rejeicaoArquivoService,
                leitorMetadadosArquivoCsv);

        when(validacaoArquivoService.ehValido(any(Path.class)))
                .thenReturn(true);

        when(estabilidadeArquivoService.aguardarEstabilizacao(any(Path.class)))
                .thenReturn(true);
    }

    @Test
    void deveProcessarArquivoComMetadadosECabecalhoValidos()
            throws IOException {

        Path arquivo = criarArquivo(
                "CAIXA-20261127-000001",
                "ORIGINAL",
                "1",
                CABECALHO_VALIDO);

        Path arquivoMovido = diretorioTemporario
                .resolve("processamento")
                .resolve(arquivo.getFileName());

        when(idempotenciaArquivoService.verificar(arquivo))
                .thenReturn(new ResultadoIdempotenciaArquivo(
                        HASH_ARQUIVO, false));

        when(movimentacaoArquivoService.moverParaProcessamento(arquivo))
                .thenReturn(arquivoMovido);

        when(jobService.iniciar(arquivoMovido, HASH_ARQUIVO))
                .thenReturn(true);

        manipulador.aoCriarArquivo(arquivo);

        var ordem = inOrder(
                idempotenciaArquivoService,
                movimentacaoArquivoService,
                jobService);

        ordem.verify(idempotenciaArquivoService)
                .verificar(arquivo);

        ordem.verify(movimentacaoArquivoService)
                .moverParaProcessamento(arquivo);

        ordem.verify(jobService)
                .iniciar(arquivoMovido, HASH_ARQUIVO);

        verifyNoInteractions(rejeicaoArquivoService);
    }

    @Test
    void deveRejeitarArquivoComCabecalhoInvalido()
            throws IOException {

        Path arquivo = criarArquivo(
                "CAIXA-20261127-000001",
                "ORIGINAL",
                "1",
                "Nome|CPF|Agência|Conta|Valor|Mês de Referência");

        manipulador.aoCriarArquivo(arquivo);

        verify(rejeicaoArquivoService).rejeitar(
                eq(arquivo),
                isNull(),
                eq(MotivoRejeicaoArquivo.CABECALHO_INVALIDO),
                eq("Cabeçalho do CSV inválido"));

        verificarProcessamentoNaoIniciado();
    }

    @Test
    void deveRejeitarArquivoComIdentificadorCargaInvalido()
            throws IOException {

        Path arquivo = criarArquivo(
                "CARGA-INVALIDA",
                "ORIGINAL",
                "1",
                CABECALHO_VALIDO);

        manipulador.aoCriarArquivo(arquivo);

        verify(rejeicaoArquivoService).rejeitar(
                eq(arquivo),
                isNull(),
                eq(MotivoRejeicaoArquivo.METADADOS_INVALIDOS),
                eq("Identificador da carga inválido: CARGA-INVALIDA"));

        verificarProcessamentoNaoIniciado();
    }

    @Test
    void deveRejeitarArquivoComTipoInvalido()
            throws IOException {

        Path arquivo = criarArquivo(
                "CAIXA-20261127-000001",
                "INVALIDO",
                "1",
                CABECALHO_VALIDO);

        manipulador.aoCriarArquivo(arquivo);

        verify(rejeicaoArquivoService).rejeitar(
                eq(arquivo),
                isNull(),
                eq(MotivoRejeicaoArquivo.METADADOS_INVALIDOS),
                eq("Tipo de arquivo inválido: INVALIDO"));

        verificarProcessamentoNaoIniciado();
    }

    @Test
    void deveRejeitarArquivoComTotalRegistrosInvalido()
            throws IOException {

        Path arquivo = criarArquivo(
                "CAIXA-20261127-000001",
                "ORIGINAL",
                "0",
                CABECALHO_VALIDO);

        manipulador.aoCriarArquivo(arquivo);

        verify(rejeicaoArquivoService).rejeitar(
                eq(arquivo),
                isNull(),
                eq(MotivoRejeicaoArquivo.METADADOS_INVALIDOS),
                eq("Total de registros deve ser maior que zero"));

        verificarProcessamentoNaoIniciado();
    }

    @Test
    void deveRejeitarArquivoQuandoOcorrerErroDeLeitura() {

        Path arquivo = diretorioTemporario.resolve("inexistente.csv");

        manipulador.aoCriarArquivo(arquivo);

        verify(rejeicaoArquivoService).rejeitar(
                eq(arquivo),
                isNull(),
                eq(MotivoRejeicaoArquivo.ERRO_LEITURA_ARQUIVO),
                any(String.class));

        verificarProcessamentoNaoIniciado();
    }

    @Test
    void deveRejeitarArquivoValidoQuandoDuplicado()
            throws IOException {

        Path arquivo = criarArquivo(
                "CAIXA-20261127-000001",
                "ORIGINAL",
                "1",
                CABECALHO_VALIDO);

        when(idempotenciaArquivoService.verificar(arquivo))
                .thenReturn(new ResultadoIdempotenciaArquivo(
                        HASH_ARQUIVO, true));

        manipulador.aoCriarArquivo(arquivo);

        verify(rejeicaoArquivoService).rejeitar(
                eq(arquivo),
                eq(HASH_ARQUIVO),
                eq(MotivoRejeicaoArquivo.DUPLICADO),
                eq("Arquivo duplicado detectado antes do processamento"));

        verifyNoInteractions(
                movimentacaoArquivoService,
                jobService);
    }

    private Path criarArquivo(
            String idCarga,
            String tipoArquivo,
            String totalRegistros,
            String cabecalho) throws IOException {

        Path arquivo = diretorioTemporario.resolve("clientes.csv");

        String conteudo = """
                idCarga|%s
                tipoArquivo|%s
                totalRegistros|%s
                %s
                REG-000001|Cliente Teste|52998224725|0001|000001|100.00|11/26
                """.formatted(
                idCarga,
                tipoArquivo,
                totalRegistros,
                cabecalho);

        return Files.writeString(arquivo, conteudo);
    }

    private void verificarProcessamentoNaoIniciado() {

        verifyNoInteractions(
                idempotenciaArquivoService,
                movimentacaoArquivoService,
                jobService);
    }
}