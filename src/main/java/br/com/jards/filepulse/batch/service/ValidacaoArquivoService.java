package br.com.jards.filepulse.batch.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.springframework.stereotype.Service;

import br.com.jards.filepulse.watcher.config.EstabilidadeArquivoProperties;

@Service
public class ValidacaoArquivoService {

    private final EstabilidadeArquivoProperties propriedadesEstabilidade;

    public ValidacaoArquivoService(
            EstabilidadeArquivoProperties propriedadesEstabilidade) {
        this.propriedadesEstabilidade = propriedadesEstabilidade;
    }

    public boolean ehValido(Path arquivo) {

        if (!Files.isRegularFile(arquivo)) {
            return false;
        }

        return arquivo.getFileName()
                .toString()
                .toLowerCase()
                .endsWith(".csv");
    }

    public boolean arquivoEstaEstavel(Path arquivo) {

        try {

            long tamanhoAnterior = -1;
            int verificacoesEstaveis = 0;
            int tentativas = 0;

            while (verificacoesEstaveis < propriedadesEstabilidade.getVerificacoesEstabilidade()
                    && tentativas < propriedadesEstabilidade.getMaximoTentativas()) {

                long tamanhoAtual = Files.size(arquivo);

                if (tamanhoAtual == tamanhoAnterior) {
                    verificacoesEstaveis++;
                } else {
                    verificacoesEstaveis = 0;
                }

                tamanhoAnterior = tamanhoAtual;
                tentativas++;

                Thread.sleep(
                        propriedadesEstabilidade.getIntervaloVerificacaoMs());
            }

            return verificacoesEstaveis >= propriedadesEstabilidade.getVerificacoesEstabilidade();

        } catch (InterruptedException e) {

            Thread.currentThread().interrupt();
            return false;

        } catch (IOException e) {

            return false;
        }
    }
}