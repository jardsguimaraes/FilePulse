package br.com.jards.filepulse.watcher;

import java.io.IOException;
import java.nio.file.Path;

import org.springframework.stereotype.Component;

import br.com.jards.filepulse.batch.exception.CabecalhoCsvInvalidoException;
import br.com.jards.filepulse.batch.reader.LeitorMetadadosArquivoCsv;
import br.com.jards.filepulse.batch.service.EstabilidadeArquivoService;
import br.com.jards.filepulse.batch.service.IdempotenciaArquivoService;
import br.com.jards.filepulse.batch.service.JobService;
import br.com.jards.filepulse.batch.service.MovimentacaoArquivoService;
import br.com.jards.filepulse.batch.service.ValidacaoArquivoService;
import br.com.jards.filepulse.watcher.enums.MotivoRejeicaoArquivo;
import br.com.jards.filepulse.watcher.service.RejeicaoArquivoService;
import lombok.extern.log4j.Log4j2;

@Component
@Log4j2
public class ManipuladorEventoArquivo {

    private final JobService jobService;
    private final ValidacaoArquivoService validacaoArquivoService;
    private final MovimentacaoArquivoService movimentacaoArquivoService;
    private final IdempotenciaArquivoService idempotenciaArquivoService;
    private final EstabilidadeArquivoService estabilidadeArquivoService;
    private final RejeicaoArquivoService rejeicaoArquivoService;
    private final LeitorMetadadosArquivoCsv leitorMetadadosArquivoCsv;

    public ManipuladorEventoArquivo(
            ValidacaoArquivoService validacaoArquivoService,
            MovimentacaoArquivoService movimentacaoArquivoService,
            JobService jobService,
            IdempotenciaArquivoService idempotenciaArquivoService,
            EstabilidadeArquivoService estabilidadeArquivoService,
            RejeicaoArquivoService rejeicaoArquivoService,
            LeitorMetadadosArquivoCsv leitorMetadadosArquivoCsv) {

        this.validacaoArquivoService = validacaoArquivoService;
        this.movimentacaoArquivoService = movimentacaoArquivoService;
        this.jobService = jobService;
        this.idempotenciaArquivoService = idempotenciaArquivoService;
        this.estabilidadeArquivoService = estabilidadeArquivoService;
        this.rejeicaoArquivoService = rejeicaoArquivoService;
        this.leitorMetadadosArquivoCsv = leitorMetadadosArquivoCsv;
    }

    public void aoCriarArquivo(Path arquivo) {

        log.info("Arquivo detectado: {}", arquivo);

        if (!validacaoArquivoService.ehValido(arquivo)) {

            rejeicaoArquivoService.rejeitar(
                    arquivo,
                    null,
                    MotivoRejeicaoArquivo.FORMATO_INVALIDO,
                    "Formato de arquivo inválido");

            return;
        }

        log.info("Arquivo csv válido: {}", arquivo);

        if (!estabilidadeArquivoService.aguardarEstabilizacao(arquivo)) {

            rejeicaoArquivoService.rejeitar(
                    arquivo,
                    null,
                    MotivoRejeicaoArquivo.ARQUIVO_INSTAVEL,
                    "Arquivo não estabilizou após o limite de tentativas");

            return;
        }

        if (!validarEstruturaCsv(arquivo)) {
            return;
        }

        var resultadoIdempotencia =
                idempotenciaArquivoService.verificar(arquivo);

        if (resultadoIdempotencia.duplicado()) {

            rejeicaoArquivoService.rejeitar(
                    arquivo,
                    resultadoIdempotencia.hashArquivo(),
                    MotivoRejeicaoArquivo.DUPLICADO,
                    "Arquivo duplicado detectado antes do processamento");

            return;
        }

        var hashArquivo = resultadoIdempotencia.hashArquivo();

        log.info("Arquivo pronto para processamento {}", arquivo);

        var arquivoMovido =
                movimentacaoArquivoService.moverParaProcessamento(arquivo);

        var jobIniciado =
                jobService.iniciar(arquivoMovido, hashArquivo);

        if (!jobIniciado) {

            rejeicaoArquivoService.rejeitar(
                    arquivoMovido,
                    hashArquivo,
                    MotivoRejeicaoArquivo.DUPLICADO,
                    "Arquivo duplicado detectado durante o início do processamento");
        }
    }

    private boolean validarEstruturaCsv(Path arquivo) {

        try {

            leitorMetadadosArquivoCsv.ler(arquivo);

        } catch (CabecalhoCsvInvalidoException e) {

            rejeicaoArquivoService.rejeitar(
                    arquivo,
                    null,
                    MotivoRejeicaoArquivo.CABECALHO_INVALIDO,
                    e.getMessage());

            return false;

        } catch (IllegalArgumentException e) {

            rejeicaoArquivoService.rejeitar(
                    arquivo,
                    null,
                    MotivoRejeicaoArquivo.METADADOS_INVALIDOS,
                    e.getMessage());

            return false;

        } catch (IOException e) {

            log.error("Erro ao ler a estrutura do arquivo {}", arquivo, e);

            rejeicaoArquivoService.rejeitar(
                    arquivo,
                    null,
                    MotivoRejeicaoArquivo.ERRO_LEITURA_ARQUIVO,
                    "Não foi possível ler a estrutura do arquivo: "
                            + e.getMessage());

            return false;
        }

        log.info("Cabeçalho e metadados do CSV validados: {}", arquivo);

        return true;
    }
}