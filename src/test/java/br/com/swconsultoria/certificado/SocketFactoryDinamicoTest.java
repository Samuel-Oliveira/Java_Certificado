package br.com.swconsultoria.certificado;

import org.apache.commons.httpclient.params.HttpConnectionParams;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.security.KeyStore;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A conexão com o webservice só pode ser aceita quando o certificado do servidor é do endereço chamado. Sem isso,
 * qualquer certificado válido de outro site (emitido por uma autoridade do cacerts) passa, e quem estiver na mesma rede
 * consegue se passar pela SEFAZ.
 *
 * <p>Os certificados de teste ficam em {@code src/test/resources/tls}: um para {@code localhost} e outro para
 * {@code outro.exemplo.com.br}, os dois confiáveis no {@code cacerts-teste.p12} (senha {@code changeit}).</p>
 */
class SocketFactoryDinamicoTest {

    private SSLServerSocket servidor;

    @AfterEach
    void fecharServidor() throws Exception {
        if (servidor != null) {
            servidor.close();
        }
    }

    @Test
    void recusaCertificadoDeOutroNome() throws Exception {
        int porta = subirServidor("tls/servidor-outro-nome.p12");
        SocketFactoryDinamico fabrica = fabrica();

        assertThrows(SSLHandshakeException.class, () -> handshake(fabrica.createSocket("localhost", porta)));
        assertThrows(SSLHandshakeException.class, () -> handshake(fabrica.createSocket("localhost", porta, null, 0)));
        assertThrows(SSLHandshakeException.class, () -> handshake(
                fabrica.createSocket("localhost", porta, null, 0, new HttpConnectionParams())));
    }

    @Test
    void aceitaCertificadoDoEnderecoChamado() throws Exception {
        int porta = subirServidor("tls/servidor-localhost.p12");
        SocketFactoryDinamico fabrica = fabrica();

        assertDoesNotThrow(() -> handshake(fabrica.createSocket("localhost", porta)));
        assertDoesNotThrow(() -> handshake(fabrica.createSocket("localhost", porta, null, 0)));
        assertDoesNotThrow(() -> handshake(fabrica.createSocket("localhost", porta, null, 0, new HttpConnectionParams())));
    }

    private static void handshake(Socket socket) throws Exception {
        try (SSLSocket ssl = (SSLSocket) socket) {
            ssl.startHandshake();
        }
    }

    private static SocketFactoryDinamico fabrica() throws Exception {
        KeyStore cliente = KeyStore.getInstance("PKCS12");
        cliente.load(null, null);
        return new SocketFactoryDinamico(cliente, "sem-certificado", "", recurso("tls/cacerts-teste.p12"), "TLSv1.2");
    }

    /** Servidor TLS local que aceita conexões e faz o handshake com o certificado indicado. */
    private int subirServidor(String certificado) throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = recurso(certificado)) {
            ks.load(in, "changeit".toCharArray());
        }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, "changeit".toCharArray());
        SSLContext contexto = SSLContext.getInstance("TLSv1.2");
        contexto.init(kmf.getKeyManagers(), null, null);
        servidor = (SSLServerSocket) contexto.getServerSocketFactory().createServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
        final SSLServerSocket aberto = servidor;
        Thread aceitar = new Thread(() -> {
            while (!aberto.isClosed()) {
                try (SSLSocket conexao = (SSLSocket) aberto.accept()) {
                    conexao.startHandshake();
                } catch (Exception ignorado) {
                    // o cliente recusou o certificado, ou o servidor foi fechado
                }
            }
        });
        aceitar.setDaemon(true);
        aceitar.start();
        return servidor.getLocalPort();
    }

    private static InputStream recurso(String caminho) {
        return SocketFactoryDinamicoTest.class.getClassLoader().getResourceAsStream(caminho);
    }
}
