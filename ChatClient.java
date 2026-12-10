import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.awt.*;
import java.awt.event.*;
import javax.swing.*;
/*
javac ChatClient.java
java ChatClient localhost 8000
*/

public class ChatClient {
    // Variáveis relacionadas com a interface gráfica --- * NÃO MODIFICAR *
    JFrame frame = new JFrame("Chat Client");
    private JTextField chatBox = new JTextField();
    private JTextArea chatArea = new JTextArea();
    // --- Fim das variáveis relacionadas coma interface gráfica

    // Se for necessário adicionar variáveis ao objecto ChatClient, devem
    // ser colocadas aqui
    private Socket clientSocket;
    private Writer outToServer; //tipo Writer nao tem problemas com acento
    private BufferedReader inFromServer;
    private final Queue<String> comandos = new ConcurrentLinkedQueue<>();

    
    // Método a usar para acrescentar uma string à caixa de texto
    // * NÃO MODIFICAR *
    public void printMessage(final String message) {
        chatArea.append(message);
    }

    
    // Construtor
    public ChatClient(String server, int port) throws IOException {

        // Inicialização da interface gráfica --- * NÃO MODIFICAR *
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        JPanel panel = new JPanel();
        panel.setLayout(new BorderLayout());
        panel.add(chatBox);
        frame.setLayout(new BorderLayout());
        frame.add(panel, BorderLayout.SOUTH);
        frame.add(new JScrollPane(chatArea), BorderLayout.CENTER);
        frame.setSize(500, 300);
        frame.setVisible(true);
        chatArea.setEditable(false);
        chatBox.setEditable(true);
        chatBox.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                try {
                    newMessage(chatBox.getText());
                } catch (IOException ex) {
                } finally {
                    chatBox.setText("");
                }
            }
        });
        frame.addWindowListener(new WindowAdapter() {
            public void windowOpened(WindowEvent e) {
                chatBox.requestFocusInWindow();
            }
        });
        // --- Fim da inicialização da interface gráfica

        // Se for necessário adicionar código de inicialização ao
        // construtor, deve ser colocado aqui

        clientSocket = new Socket(server, port);
        outToServer = new OutputStreamWriter(clientSocket.getOutputStream(), "UTF-8");
        inFromServer = new BufferedReader(new InputStreamReader(clientSocket.getInputStream(), "UTF-8")); //maquinas novas nao precisa do UTF-8
    }


    // Método invocado sempre que o utilizador insere uma mensagem
    // na caixa de entrada
    public void newMessage(String message) throws IOException {
        // PREENCHER AQUI com código que envia a mensagem ao servidor
        if (message.isEmpty()) {
            return;
        }
        if (message.charAt(0)=='/') {
            String[] command = message.split(" ", 2);
            switch(command[0]) {
				case "/nick":
				case "/join":
				case "/leave":
				case "/priv":
                    comandos.add(message);
                    break;
                case "/bye":
                    break;
				default:
					message = "/" + message;
					break;
			}
        }
        outToServer.write(message + "\n");
        outToServer.flush(); //sem o flush pode ficar preso no writer
    }

    
    // Método principal do objecto
    public void run() throws IOException {
        String servermessage;
        while((servermessage = inFromServer.readLine())!=null) {
            processMessage(servermessage);
        }

    }
    
    public void processMessage(String msg) {
        //Divide msg nos primeiros 2 espaços
        String[] splitmsg = msg.split(" ", 3);

        switch (splitmsg[0]) {
            case "OK": //o
                processOkError(true);
                break;
            case "ERROR": //o
                processOkError(false);
                break;
            case "MESSAGE": //o
                if (splitmsg.length == 3) printMessage(splitmsg[1]+ ": " + splitmsg[2] + "\n");
                break;
            case "NEWNICK": //o
                if (splitmsg.length == 3) printMessage(splitmsg[1] +" mudou de nome para " + splitmsg[2] + ".\n");
                break;
            case "JOINED": //o
                if (splitmsg.length == 2) printMessage(splitmsg[1]+ " entrou na sala.\n");
                break;
            case "LEFT": //o
                if (splitmsg.length == 2) printMessage(splitmsg[1]+ " saiu da sala.\n");
                break;
            case "BYE": //o?
                printMessage("Saíste do chat.\n");
                break;
            case "PRIVATE":
                if (splitmsg.length == 3) printMessage("[PRIVADO] " + splitmsg[1] + ": " + splitmsg[2] + "\n");
                break;
            default:
                //nada?
                break;
        }
    }

    public void processOkError(boolean ok) {
        String cmd = comandos.poll();
        if (cmd == null) {
            if (!ok) printMessage("Erro: algo deu errado.\n");
            return;
        }
        String[] instr = cmd.split(" ", 3);
        switch(instr[0]) {
			case "/nick"://o
                if (ok) printMessage("O teu nome é "+ instr[1] +".\n");
                if (!ok) printMessage("Erro ao atribuir nome.\n");
                break;
            case "/join": //o
                if (ok) printMessage("Entraste na sala " + instr[1] + ".\n");
                if (instr.length>1) {
                    if (!ok) printMessage("Erro ao entrar na sala " + instr[1] + ".\n");
                    }
                else 
                    printMessage("Digite o nome da sala (/join NOME_DA_SALA).\n");
                break;
            case "/leave"://o
                if (ok) printMessage("Saíste da sala.\n");
                if (!ok) printMessage("Erro ao sair da sala.\n");
                break;
            case "/priv"://o
                if (instr.length>2) {
                    if (ok) printMessage("[PRIVADO para "+instr[1]+"] "+ instr[2]+"\n");
                }
                if (!ok) printMessage("Erro ao mandar mensagem privada.\n");
                break;
			default:
				break;
			}
        return;
    }

    // Instancia o ChatClient e arranca-o invocando o seu método run()
    // * NÃO MODIFICAR *
    public static void main(String[] args) throws IOException {
        ChatClient client = new ChatClient(args[0], Integer.parseInt(args[1]));
        client.run();
    }
}