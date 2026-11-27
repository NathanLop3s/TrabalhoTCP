public class Protocolo {

    public static final String LOGIN = "LOGIN";
    public static final String OK = "OK";
    public static final String MSG = "MSG";
    public static final String BROADCAST = "BROADCAST";
    public static final String USERS = "USERS";
    public static final String UPLOAD = "UPLOAD";
    public static final String NEW_FILE = "NEW_FILE";
    public static final String FILE_LIST = "FILE_LIST";
    public static final String DOWNLOAD = "DOWNLOAD";
    public static final String LOGOUT = "LOGOUT";
    public static final String ERROR = "ERROR";

    public static final String SEP = "|";
    public static final String SEP_REGEX = "\\|";

    public static final int PORTA_PADRAO = 5000;

    public static final int TAM_BLOCO = 64 * 1024;

    public static String montar(String... campos) {
        return String.join(SEP, campos);
    }

    public static String[] separar(String linha, int limite) {
        return linha.split(SEP_REGEX, limite);
    }

    public static String limpar(String texto) {
        return texto.replace("\r", " ").replace("\n", " ");
    }

    public static String tamanhoLegivel(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format("%.1f MB", bytes / (1024.0 * 1024));
        return String.format("%.1f GB", bytes / (1024.0 * 1024 * 1024));
    }
}
