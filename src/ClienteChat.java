import java.awt.BorderLayout;
import java.awt.GridLayout;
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
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;


public class ClienteChat extends JFrame {

    private static final long serialVersionUID = 1L;

    // Rede
    private Socket socket;
    private BufferedReader entrada;
    private PrintWriter out;
    private String nick;
    private String ip;
    private int porta;

    // Tela
    private final JTextField campoIp = new JTextField("127.0.0.1", 10);
    private final JTextField campoPorta = new JTextField(String.valueOf(Protocolo.PORTA_PADRAO), 5);
    private final JTextField campoNick = new JTextField(10);
    private final JButton botaoConectar = new JButton("Conectar");

    private final JTextArea areaChat = new JTextArea();
    private final JTextField campoMensagem = new JTextField(25);
    private final JButton botaoEnviar = new JButton("Enviar");

    private final DefaultListModel<String> modeloUsuarios = new DefaultListModel<>();
    private final JList<String> listaUsuarios = new JList<>(modeloUsuarios);

    private final DefaultListModel<String> modeloArquivos = new DefaultListModel<>();
    private final JList<String> listaArquivos = new JList<>(modeloArquivos);
    private final List<String> nomesArquivos = new ArrayList<>();

    private final JButton botaoUpload = new JButton("Enviar arquivo");
    private final JButton botaoDownload = new JButton("Baixar arquivo");
    private final JProgressBar progresso = new JProgressBar(0, 100);
    private final JLabel status = new JLabel(" Status: desconectado");

    public ClienteChat() {
        super("Chat TCP");
        montarTela();

        botaoConectar.addActionListener(e -> new Thread(this::conectar).start());
        botaoEnviar.addActionListener(e -> enviarMensagem());
        campoMensagem.addActionListener(e -> enviarMensagem());
        botaoUpload.addActionListener(e -> escolherEEnviarArquivo());
        botaoDownload.addActionListener(e -> escolherEBaixarArquivo());
        estadoConectado(false);
    }

    private void montarTela() {
        JPanel topo = new JPanel();
        topo.add(new JLabel("IP"));
        topo.add(campoIp);
        topo.add(new JLabel("Porta"));
        topo.add(campoPorta);
        topo.add(new JLabel("Nickname"));
        topo.add(campoNick);
        topo.add(botaoConectar);

        areaChat.setEditable(false);
        areaChat.setLineWrap(true);
        JPanel meio = new JPanel(new GridLayout(1, 3));
        meio.add(new JScrollPane(areaChat));
        meio.add(new JScrollPane(listaUsuarios));
        meio.add(new JScrollPane(listaArquivos));

        JPanel acoes = new JPanel();
        acoes.add(campoMensagem);
        acoes.add(botaoEnviar);
        acoes.add(botaoUpload);
        acoes.add(botaoDownload);
        acoes.add(progresso);

        JPanel baixo = new JPanel(new GridLayout(2, 1));
        baixo.add(acoes);
        baixo.add(status);

        add(topo, BorderLayout.NORTH);
        add(meio, BorderLayout.CENTER);
        add(baixo, BorderLayout.SOUTH);
        setSize(900, 450);

        setDefaultCloseOperation(EXIT_ON_CLOSE);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                if (out != null) out.println(Protocolo.LOGOUT);
                try {
                    if (socket != null) socket.close();
                } catch (IOException ignorado) { }
            }
        });
    }

    // Conexão

    private void conectar() {
        String nickDigitado = campoNick.getText().trim();
        if (nickDigitado.isEmpty()) {
            setStatus("digite um nickname");
            return;
        }
        try {
            ip = campoIp.getText().trim();
            porta = Integer.parseInt(campoPorta.getText().trim());
            setStatus("conectando...");

            socket = new Socket();
            socket.connect(new InetSocketAddress(ip, porta), 5000);
            entrada = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);

            out.println(Protocolo.montar(Protocolo.LOGIN, nickDigitado));
            String resposta = entrada.readLine();
            if (resposta == null || resposta.startsWith(Protocolo.ERROR)) {
                String motivo = (resposta == null) ? "servidor fechou a conexão"
                        : Protocolo.separar(resposta, 3)[2];
                socket.close();
                out = null;
                setStatus("erro - " + motivo);
                return;
            }
            nick = nickDigitado;
            estadoConectado(true);
            setStatus("conectado como " + nick);

            new Thread(this::receber).start();
        } catch (NumberFormatException e) {
            setStatus("porta inválida");
        } catch (IOException e) {
            out = null;
            setStatus("servidor indisponível");
        }
    }

    private void receber() {
        try {
            String linha;
            while ((linha = entrada.readLine()) != null) {
                final String l = linha;
                SwingUtilities.invokeLater(() -> tratarMensagem(l));
            }
        } catch (IOException e) {
        }
        out = null;
        setStatus("conexão perdida");
        escrever("Conexão perdida com o servidor.");
        estadoConectado(false);
    }

    private void tratarMensagem(String linha) {
        String comando = Protocolo.separar(linha, 2)[0];
        switch (comando) {
            case Protocolo.BROADCAST: {
                String[] p = Protocolo.separar(linha, 4);
                if (p[1].equals("SISTEMA")) {
                    escrever("[" + p[2] + "] " + p[3]);
                } else {
                    escrever("[" + p[2] + "] " + p[1] + ": " + p[3]);
                }
                break;
            }
            case Protocolo.NEW_FILE: {
                String[] p = Protocolo.separar(linha, 4);
                escrever("*** " + p[3] + " enviou " + p[1] + " – "
                        + Protocolo.tamanhoLegivel(Long.parseLong(p[2])) + " ***");
                break;
            }
            case Protocolo.USERS: {
                String[] p = Protocolo.separar(linha, -1);
                modeloUsuarios.clear();
                for (int i = 1; i < p.length; i++) modeloUsuarios.addElement(p[i]);
                break;
            }
            case Protocolo.FILE_LIST: {
                String[] p = Protocolo.separar(linha, -1);
                modeloArquivos.clear();
                nomesArquivos.clear();
                for (int i = 1; i + 2 < p.length; i += 3) {
                    nomesArquivos.add(p[i]);
                    modeloArquivos.addElement(p[i] + " - "
                            + Protocolo.tamanhoLegivel(Long.parseLong(p[i + 1])) + " - " + p[i + 2]);
                }
                break;
            }
            case Protocolo.ERROR: {
                String[] p = Protocolo.separar(linha, 3);
                escrever("ERRO: " + (p.length > 2 ? p[2] : linha));
                break;
            }
        }
    }

    private void enviarMensagem() {
        String texto = campoMensagem.getText().trim();
        if (texto.isEmpty() || out == null) return;
        out.println(Protocolo.montar(Protocolo.MSG, Protocolo.limpar(texto)));
        campoMensagem.setText("");
    }

    // Envio de arquivos

    private Socket conexaoArquivos() throws IOException {
        Socket s = new Socket();
        s.connect(new InetSocketAddress(ip, porta + 1), 5000);
        return s;
    }

    private void escolherEEnviarArquivo() {
        JFileChooser fc = new JFileChooser();
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File arquivo = fc.getSelectedFile();
        new Thread(() -> upload(arquivo)).start();
    }

    private void upload(File arquivo) {
        transferindo(true);
        setStatus("enviando " + arquivo.getName() + "...");
        try (Socket s = conexaoArquivos();
             DataOutputStream out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));
             DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream()))) {

            long tamanho = arquivo.length();
            out.writeUTF(Protocolo.montar(Protocolo.UPLOAD, nick, arquivo.getName()));
            out.writeLong(tamanho);

            try (FileInputStream arq = new FileInputStream(arquivo)) {
                byte[] buffer = new byte[Protocolo.TAM_BLOCO];
                long enviados = 0;
                int lidos;
                while ((lidos = arq.read(buffer)) > 0) {
                    out.write(buffer, 0, lidos);
                    enviados += lidos;
                    progresso(enviados, tamanho);
                }
            }
            out.flush();

            String[] resp = Protocolo.separar(in.readUTF(), 3);
            if (resp[0].equals(Protocolo.OK)) {
                setStatus("upload concluído: " + resp[1]);
            } else {
                setStatus("erro no upload - " + resp[2]);
            }
        } catch (IOException e) {
            setStatus("erro no upload - conexão perdida");
        } finally {
            transferindo(false);
        }
    }

    // Download

    private void escolherEBaixarArquivo() {
        int i = listaArquivos.getSelectedIndex();
        if (i < 0) {
            setStatus("selecione um arquivo na lista");
            return;
        }
        String nome = nomesArquivos.get(i);
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File(nome));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File destino = fc.getSelectedFile();
        new Thread(() -> download(nome, destino)).start();
    }

    private void download(String nome, File destino) {
        transferindo(true);
        setStatus("baixando " + nome + "...");
        boolean ok = false;
        try (Socket s = conexaoArquivos();
             DataOutputStream out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));
             DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream()))) {

            out.writeUTF(Protocolo.montar(Protocolo.DOWNLOAD, nick, nome));
            out.flush();

            String[] resp = Protocolo.separar(in.readUTF(), 3);
            if (resp[0].equals(Protocolo.ERROR)) {
                setStatus("erro no download - " + resp[2]);
                return;
            }
            long tamanho = in.readLong();
            try (FileOutputStream arq = new FileOutputStream(destino)) {
                byte[] buffer = new byte[Protocolo.TAM_BLOCO];
                long falta = tamanho;
                while (falta > 0) {
                    int lidos = in.read(buffer, 0, (int) Math.min(buffer.length, falta));
                    if (lidos < 0) throw new EOFException("conexão caiu no meio do download");
                    arq.write(buffer, 0, lidos);
                    falta -= lidos;
                    progresso(tamanho - falta, tamanho);
                }
            }
            ok = true;
            setStatus("download concluído: " + destino.getAbsolutePath());
        } catch (IOException e) {
            setStatus("erro no download - conexão perdida");
        } finally {
            if (!ok) destino.delete();
            transferindo(false);
        }
    }

    // Atualização da tela

    private void escrever(String texto) {
        SwingUtilities.invokeLater(() -> areaChat.append(texto + "\n"));
    }

    private void setStatus(String texto) {
        SwingUtilities.invokeLater(() -> status.setText(" Status: " + texto));
    }

    private void progresso(long feito, long total) {
        int pct = (total == 0) ? 100 : (int) (feito * 100 / total);
        SwingUtilities.invokeLater(() -> progresso.setValue(pct));
    }

    private void transferindo(boolean sim) {
        SwingUtilities.invokeLater(() -> {
            if (sim) progresso.setValue(0);
            botaoUpload.setEnabled(!sim && out != null);
            botaoDownload.setEnabled(!sim && out != null);
        });
    }

    private void estadoConectado(boolean conectado) {
        SwingUtilities.invokeLater(() -> {
            botaoConectar.setEnabled(!conectado);
            campoMensagem.setEnabled(conectado);
            botaoEnviar.setEnabled(conectado);
            botaoUpload.setEnabled(conectado);
            botaoDownload.setEnabled(conectado);
            if (!conectado) modeloUsuarios.clear();
        });
    }

    public static void main(String[] args) {
        new ClienteChat().setVisible(true);
    }
}