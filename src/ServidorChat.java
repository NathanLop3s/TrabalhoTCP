import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class ServidorChat {

    static final File PASTA = new File("arquivos_servidor");
    static final File PASTA_PARCIAIS = new File(PASTA, ".parciais");

    static final Map<String, ConexaoCliente> clientes = new ConcurrentHashMap<>();
    static final Map<String, String> autores = new ConcurrentHashMap<>();

    public static void main(String[] args) throws IOException {
        int porta = (args.length > 0) ? Integer.parseInt(args[0]) : Protocolo.PORTA_PADRAO;
        PASTA.mkdirs();
        PASTA_PARCIAIS.mkdirs();

        try (ServerSocket servidorChat = new ServerSocket(porta);
             ServerSocket servidorArquivos = new ServerSocket(porta + 1)) {
            Log.registrar(null, null, "INICIO", "OK", "Chat na porta " + porta + ", arquivos na porta "
                    + (porta + 1) + ", pasta: " + PASTA.getAbsolutePath());

            new Thread(() -> aceitarArquivos(servidorArquivos)).start();

            while (true) {
                Socket s = servidorChat.accept();
                Log.registrar(s, null, "CONEXAO", "OK", "Nova conexão de chat");
                new Thread(new ConexaoCliente(s)).start();
            }
        }
    }

    // uma thread por cliente

    static class ConexaoCliente implements Runnable {
        final Socket socket;
        PrintWriter out;
        String nick;

        ConexaoCliente(Socket socket) {
            this.socket = socket;
        }

        synchronized void enviar(String linha) {
            if (out != null) {
                out.println(linha);
                out.flush();
            }
        }

        @Override
        public void run() {
            boolean logado = false;
            boolean logoutNormal = false;
            try (BufferedReader in = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {
                out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));

                String linha = in.readLine();
                if (linha == null) return;
                String[] p = Protocolo.separar(linha, 2);
                if (!p[0].equals(Protocolo.LOGIN) || p.length < 2 || !nickValido(p[1].trim())) {
                    enviar(Protocolo.montar(Protocolo.ERROR, "400",
                            "Login inválido"));
                    Log.registrar(socket, null, "LOGIN", "ERRO", "Login inválido: " + linha);
                    return;
                }
                nick = p[1].trim();

                if (clientes.putIfAbsent(nick, this) != null) {
                    enviar(Protocolo.montar(Protocolo.ERROR, "409", "Nickname '" + nick + "' já está em uso"));
                    Log.registrar(socket, nick, "LOGIN", "ERRO", "Nickname duplicado, recusado");
                    nick = null;
                    return;
                }
                logado = true;
                enviar(Protocolo.montar(Protocolo.OK, nick));
                Log.registrar(socket, nick, "LOGIN", "OK", "Entrou no chat");
                enviar(listaArquivos());
                avisoSistema(nick + " entrou no chat");
                enviarUsuarios();

                while ((linha = in.readLine()) != null) {
                    p = Protocolo.separar(linha, 2);
                    if (p[0].equals(Protocolo.MSG) && p.length == 2) {
                        String texto = Protocolo.limpar(p[1]);
                        Log.registrar(socket, nick, "MSG", "OK", texto);
                        broadcast(Protocolo.montar(Protocolo.BROADCAST, nick, agora(), texto));
                    } else if (p[0].equals(Protocolo.LOGOUT)) {
                        logoutNormal = true;
                        break;
                    } else {
                        enviar(Protocolo.montar(Protocolo.ERROR, "400", "Comando desconhecido"));
                        Log.registrar(socket, nick, "COMANDO", "ERRO", "Comando desconhecido: " + linha);
                    }
                }
            } catch (IOException e) {
            } finally {
                if (logado) {
                    clientes.remove(nick, this);
                    if (logoutNormal) {
                        Log.registrar(socket, nick, "LOGOUT", "OK", "Saiu do chat");
                    } else {
                        Log.registrar(socket, nick, "DESCONEXAO", "ERRO", "Conexão perdida (desconexão abrupta)");
                    }
                    avisoSistema(nick + " saiu do chat");
                    enviarUsuarios();
                }
                try { socket.close(); } catch (IOException ignorado) { }
            }
        }
    }

    static boolean nickValido(String nick) {
        return !nick.isEmpty();
    }

    // todos veem

    static void broadcast(String linha) {
        for (ConexaoCliente c : clientes.values()) {
            c.enviar(linha);
        }
    }

    static void avisoSistema(String texto) {
        broadcast(Protocolo.montar(Protocolo.BROADCAST, "SISTEMA", agora(), texto));
    }

    static void enviarUsuarios() {
        String[] nomes = clientes.keySet().toArray(new String[0]);
        Arrays.sort(nomes);
        String linha = Protocolo.USERS + (nomes.length > 0 ? Protocolo.SEP + String.join(Protocolo.SEP, nomes) : "");
        broadcast(linha);
    }

    static String listaArquivos() {
        File[] arquivos = PASTA.listFiles(File::isFile);
        StringBuilder sb = new StringBuilder(Protocolo.FILE_LIST);
        if (arquivos != null) {
            Arrays.sort(arquivos);
            for (File f : arquivos) {
                sb.append(Protocolo.SEP).append(f.getName())
                  .append(Protocolo.SEP).append(f.length())
                  .append(Protocolo.SEP).append(autores.getOrDefault(f.getName(), "desconhecido"));
            }
        }
        return sb.toString();
    }

    static String agora() {
        return new SimpleDateFormat("dd/MM/yyyy HH:mm:ss").format(new Date());
    }

    // cada transferência e uma trhead

    static void aceitarArquivos(ServerSocket servidor) {
        while (true) {
            try {
                Socket s = servidor.accept();
                new Thread(() -> tratarArquivo(s), "transferencia").start();
            } catch (IOException e) {
                Log.registrar(null, null, "ARQUIVOS", "ERRO", "accept: " + e.getMessage());
            }
        }
    }

    static void tratarArquivo(Socket s) {
        try (Socket socket = s;
             DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
             DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()))) {

            String[] p = Protocolo.separar(in.readUTF(), 3);
            if (p.length < 3) {
                responderErro(out, socket, null, "400", "Pedido de arquivo mal formado");
                return;
            }
            String nick = p[1];
            String nome = p[2];

            if (p[0].equals(Protocolo.UPLOAD)) {
                receberUpload(socket, in, out, nick, nome);
            } else if (p[0].equals(Protocolo.DOWNLOAD)) {
                enviarDownload(socket, out, nick, nome);
            } else {
                responderErro(out, socket, nick, "400", "Comando desconhecido: " + p[0]);
            }
        } catch (IOException e) {
            Log.registrar(s, null, "ARQUIVO", "ERRO", "Falha na conexão de arquivo: " + e.getMessage());
        }
    }

    static void receberUpload(Socket socket, DataInputStream in, DataOutputStream out,
                              String nick, String nome) throws IOException {
        long tamanho = in.readLong();
        Log.registrar(socket, nick, "UPLOAD", "INICIO", nome + " (" + Protocolo.tamanhoLegivel(tamanho) + ")");

        File parcial = File.createTempFile("upload_", ".part", PASTA_PARCIAIS);
        try {
            try (FileOutputStream arq = new FileOutputStream(parcial)) {
                byte[] buffer = new byte[Protocolo.TAM_BLOCO];
                long falta = tamanho;
                while (falta > 0) {
                    int lidos = in.read(buffer, 0, (int) Math.min(buffer.length, falta));
                    if (lidos < 0) {
                        throw new EOFException("cliente desconectou: recebidos "
                                + (tamanho - falta) + " de " + tamanho + " bytes");
                    }
                    arq.write(buffer, 0, lidos);
                    falta -= lidos;
                }
            }
        } catch (IOException e) {
            parcial.delete();
            Log.registrar(socket, nick, "UPLOAD", "ERRO", nome + " interrompido, arquivo parcial descartado ("
                    + e.getMessage() + ")");
            return;
        }

        File destino;
        synchronized (ServidorChat.class) {
            destino = nomeLivre(nome);
            Files.move(parcial.toPath(), destino.toPath());
            autores.put(destino.getName(), nick);
        }
        out.writeUTF(Protocolo.montar(Protocolo.OK, destino.getName()));
        out.flush();

        String obs = destino.getName().equals(nome) ? "" : " (nome duplicado, renomeado para " + destino.getName() + ")";
        Log.registrar(socket, nick, "UPLOAD", "OK", nome + " salvo, " + tamanho + " bytes" + obs);

        broadcast(Protocolo.montar(Protocolo.NEW_FILE, destino.getName(), String.valueOf(tamanho), nick));
        broadcast(listaArquivos());
    }

    static void enviarDownload(Socket socket, DataOutputStream out, String nick, String nome) throws IOException {
        File arquivo = new File(PASTA, nome);
        if (!arquivo.isFile()) {
            responderErro(out, socket, nick, "404", "Arquivo inexistente: " + nome);
            return;
        }
        long tamanho = arquivo.length();
        Log.registrar(socket, nick, "DOWNLOAD", "INICIO", nome + " (" + Protocolo.tamanhoLegivel(tamanho) + ")");
        try (FileInputStream arq = new FileInputStream(arquivo)) {
            out.writeUTF(Protocolo.montar(Protocolo.OK, nome));
            out.writeLong(tamanho);
            byte[] buffer = new byte[Protocolo.TAM_BLOCO];
            int lidos;
            while ((lidos = arq.read(buffer)) > 0) {
                out.write(buffer, 0, lidos);
            }
            out.flush();
            Log.registrar(socket, nick, "DOWNLOAD", "OK", nome + " enviado, " + tamanho + " bytes");
        } catch (IOException e) {
            Log.registrar(socket, nick, "DOWNLOAD", "ERRO", nome + " interrompido (cliente desconectou)");
        }
    }

    static void responderErro(DataOutputStream out, Socket socket, String nick,
                              String codigo, String msg) throws IOException {
        Log.registrar(socket, nick, "ERROR", "ENVIADO", codigo + " " + msg);
        out.writeUTF(Protocolo.montar(Protocolo.ERROR, codigo, msg));
        out.flush();
    }

    static File nomeLivre(String nome) {
        File f = new File(PASTA, nome);
        if (!f.exists()) return f;
        int ponto = nome.lastIndexOf('.');
        String base = (ponto > 0) ? nome.substring(0, ponto) : nome;
        String ext = (ponto > 0) ? nome.substring(ponto) : "";
        for (int n = 1; ; n++) {
            f = new File(PASTA, base + " (" + n + ")" + ext);
            if (!f.exists()) return f;
        }
    }

}