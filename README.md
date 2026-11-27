# Mini Servidor de Chat (TCP)

Requisito: JDK 17+ (`java -version`).

## Compilar (dentro da pasta `src`)

```
javac -encoding UTF-8 *.java
```

## Executar o servidor

```
java ServidorChat
```

Usa a porta 5000 para o chat e a 5001 para os arquivos.

## Executar o cliente

```
java ClienteChat
```

Na tela, preencha o IP do servidor, a porta (5000) e o nickname, e clique em **Conectar**.
