import java.io.*;
import java.net.*;
import java.nio.*;
import java.nio.channels.*;
import java.nio.charset.*;
import java.util.*;

public class ChatServer {
  // A pre-allocated buffer for the received data
  static private final int bufsize = 16384;

	private static Set<String> names=new HashSet<>();//todos os nomes aqui

	private static Map<String,Set<ClientData>> salas=new HashMap<>();//salas e users la dentro
	private static Map<String, ClientData> usersByName = new HashMap<>();

  //estados
 	private enum ClientState{
		INIT,
		OUTSIDE,
		INSIDE
	}



	private static class ClientData {
		private final ByteArrayOutputStream pendingInput=new ByteArrayOutputStream();

		private final Queue<ByteBuffer> pendingOutput=new ArrayDeque<>();

		private SelectionKey key;//a chave q o seleciona pq agr temos ClientData<->Key da pra mover entre eles

		private String nickname="";
		private String room="";
		private String whopriv="";

		private ClientState state=ClientState.INIT;

		private boolean closing = false;
		private boolean detached = false;
	}

  // Decoder for incoming text -- assume UTF-8
  static private final Charset charset = Charset.forName("UTF8");
  static private final CharsetDecoder decoder = charset.newDecoder();


  static public void main(String args[]) throws Exception {
	  names.clear();
	  salas.clear();
	  usersByName.clear();
    // Parse port from command line
    int port = Integer.parseInt(args[0]);
    
    try {
      // Instead of creating a ServerSocket, create a ServerSocketChannel para usar o selector
      ServerSocketChannel ssc = ServerSocketChannel.open();

      // Set it to non-blocking, so we can use select
      ssc.configureBlocking(false);

      // Get the Socket connected to this channel, and bind it to the
      // listening port
      ServerSocket ss = ssc.socket();
      InetSocketAddress isa = new InetSocketAddress(port);
      ss.bind(isa);

      // Create a new Selector for selecting
      Selector selector = Selector.open();

      // Register the ServerSocketChannel, so we can listen for incoming
      // connections
      ssc.register( selector, SelectionKey.OP_ACCEPT ); //manda o selector vigiar o ssc ate dar OP_ACCEPT
      System.out.println( "Listening on port "+port );

      while (true) {
        // See if we've had any activity -- either an incoming connection,
        // or incoming data on an existing connection
        int num = selector.select();

        // If we don't have any activity, loop around and wait again
        if (num == 0) {
          continue;
        }

        // Get the keys corresponding to the activity that has been
        // detected, and process them one by one
        Set<SelectionKey> keys = selector.selectedKeys();
        Iterator<SelectionKey> it = keys.iterator();

        while (it.hasNext()) {
          // Get a key representing one of bits of I/O activity
          SelectionKey key = it.next();

          // What kind of activity is it?
          if (key.isAcceptable()) { //NOVA LIGACAO

            // It's an incoming connection.  Register this socket with the Selector
            SocketChannel sc = ssc.accept();
            if(sc!=null) {
              System.out.println("Got connection from "+sc);
              sc.configureBlocking(false);
              
              //dar ler
              SelectionKey clientKey=sc.register(selector, SelectionKey.OP_READ);

              // Give this client its own data and input buffer
              ClientData client=new ClientData();
              client.key=clientKey;
              clientKey.attach(client);//tem 2 sentidos client e chave
            }
          } 
          else if (key.isReadable()) { //MENSAGENS DUM CLIENTE
            SocketChannel sc = null;

            try {
              // It's incoming data on a connection -- process it
              sc = (SocketChannel)key.channel();

              boolean ok = processInput(key, selector);

              // If the connection is dead, remove it from the selector
              // and close it
		if (!ok) {
		    ClientData client = (ClientData) key.attachment();

		    detachClient(client);

		    key.cancel();
		    sc.close();
		}
            } catch (IOException ie) {

		    ClientData client = (ClientData) key.attachment();

		    detachClient(client);

		    key.cancel();

		    if (sc != null) {
			try {
			    sc.close();
			} catch (IOException ignored) {
			}
		    }
		}
          }

          //fazer output para o client receber o q lhe cabe receber
          if(key.isValid() && key.isWritable()){
            try{processOutput(key);}
	    catch(IOException ie){
		    ClientData client = (ClientData) key.attachment();

		    detachClient(client);

		    key.cancel();
		    key.channel().close();
		}
          }
        }

        // We remove the selected keys, because we've dealt with them.
        keys.clear();
      }
    } catch( IOException ie ) {
      System.err.println( ie );
    }
  }


  // Just read the message from the socket and send it to stdout
  static private boolean processInput(SelectionKey writerkey, Selector selector) throws IOException {
    SocketChannel sc = (SocketChannel)writerkey.channel();

    //get the client data only that one
    ClientData client=(ClientData) writerkey.attachment();

    ByteBuffer readBuffer=ByteBuffer.allocate(bufsize);

    int bytesRead=sc.read(readBuffer);

    // Client disconnected
    if (bytesRead == -1) {
    	return false;
    }

    // No data currently available
    if (bytesRead == 0) {
    	return true;
    }

    readBuffer.flip(); //limite=posicao

    // Process every byte received
    while(readBuffer.hasRemaining()) {
	    byte nextByte=readBuffer.get();
	    if(nextByte=='\n') {
		    // A complete message has arrived
		    byte[] lineBytes = client.pendingInput.toByteArray();
		    client.pendingInput.reset();
		    // Remove optional carriage return
		    int lineLength = lineBytes.length;
		      if(lineLength>0 && lineBytes[lineLength-1]=='\r') {
			      lineLength--;
          }
		    // Decode the complete message
		    String message=new String(lineBytes, 0, lineLength, StandardCharsets.UTF_8);
		    // Process the complete message
		    processCompleteLine(client, selector, message);
		    if (client.closing) {
				    return true;
			}
	    } 
      else {
		    // Save incomplete message data
		    client.pendingInput.write(nextByte);
		  }
	  }
	  return true;
  }
  
	// Processes one complete message
	static private void processCompleteLine(
		ClientData sender,
		Selector selector,
		String message
		)throws IOException{

	  //message
	
		if(message.length()==0){//se so fez \n ignoramos
			return;
		}
		//a mensagem(qualquer cena incluindo comandos) chegou aqui se printar algo
		System.out.println("RECEIVED: " + message);

		if(message.charAt(0)=='/'&& message.length()==1) {//se mandou so / tratamos como um comando errado num special case para ser mais facil
			send2user(sender,"ERROR");
			return;
		}
	
		if(message.charAt(0)=='/'&& message.charAt(1)!='/') {//se tem // entao passa para mensagem normal
			//entao e um commando

		System.out.println("got to command");

			int space_pos=message.indexOf(' ');
			String command;
			if(space_pos==-1){//nao tem espacos logo e so uma palavra
				command=message.substring(1);
			}
			else{
				command=message.substring(1,space_pos);
			}
			//agr temos command para saber qual commando


		System.out.println("got to switch case command");
			switch(command){
				case "nick":
		System.out.println("got to nick command");
					if(space_pos==-1){
						send2user(sender,"ERROR");
						break;
					}
					String newname=message.substring(space_pos+1);
					if(newname.length()==0||newname.contains(" ")){
						send2user(sender,"ERROR");
						break;
					}
					String oldname=sender.nickname;

					if(sender.nickname.equals(newname)){
						send2user(sender,"OK");
						break;
					}

					if(names.contains(newname)){
						send2user(sender,"ERROR");
						break;
					}
					sender.nickname=newname;
					if(!oldname.isEmpty()){
						names.remove(oldname);
						usersByName.remove(oldname);
					}
					names.add(newname);
					usersByName.put(newname,sender);

					if(sender.state==ClientState.INIT){
						sender.state=ClientState.OUTSIDE;
					}
					send2user(sender,"OK");

					if(sender.state==ClientState.INSIDE){
						broadcastToOthers(sender.room,sender,"NEWNICK "+oldname+" "+newname);
					}

					break;
				case "join":
					if(sender.state==ClientState.INIT){
						send2user(sender,"ERROR");
						break;
					}
					if(space_pos==-1){
						send2user(sender,"ERROR");
						break;
					}
					String newroom=message.substring(space_pos+1);

					if(newroom.length()==0){
						send2user(sender,"ERROR");
						break;
					}
					if(newroom.equals(sender.room)&&sender.state==ClientState.INSIDE){
						send2user(sender,"OK");
						break;
					}
					String oldRoom=sender.room;
					if(!sender.room.equals("")){
						broadcastToOthers(oldRoom,sender,"LEFT "+sender.nickname);
						takefromroom(sender,sender.room);
					}
					joinroom(sender,newroom);

					broadcastToOthers(newroom,sender,"JOINED "+sender.nickname);

					send2user(sender,"OK");

					break;
				case "leave":
					if(space_pos!=-1||sender.state!=ClientState.INSIDE){
						send2user(sender,"ERROR");
						break;
					}
					broadcastToOthers(sender.room,sender,"LEFT "+sender.nickname);
					takefromroom(sender,sender.room);

					send2user(sender,"OK");

					break;
				case "bye":
					if(space_pos!=-1){
						send2user(sender,"ERROR");
						break;
					}
					send2user(sender,"BYE");
					detachClient(sender);
					sender.closing=true;
					sender.key.interestOps(SelectionKey.OP_WRITE);

					break;
				case "priv":

				    if (sender.state == ClientState.INIT || space_pos == -1) {
					send2user(sender, "ERROR");
					break;
				    }

				    String arguments = message.substring(space_pos + 1);

				    int separator = arguments.indexOf(' ');

				    if (separator <= 0 || separator == arguments.length() - 1) {
					send2user(sender, "ERROR");
					break;
				    }

				    String targetName = arguments.substring(0, separator);
				    String privateMessage = arguments.substring(separator + 1);

				    ClientData target = usersByName.get(targetName);

				    if (target == null || target.detached) {
					send2user(sender, "ERROR");
					break;
				    }

				    send2user(sender, "OK");

				    send2user(
					target,
					"PRIVATE " + sender.nickname + " " + privateMessage
				    );

				    break;
				default:
					send2user(sender, "ERROR");
					break;
			}
			return;//acabou o codigo dos comandos
		}

		//message normal
		System.out.println("got to normal message");


		if(sender.state!=ClientState.INSIDE){
			send2user(sender,"ERROR");
			return;
		}

		if(message.charAt(0)=='/'){
			message=message.substring(1);
		}
	  
    // Prepare the message for broadcasting
		broadcast(sender,message);
	}

	static private void send2user(ClientData user,String message){
		if (user == null || user.key == null || !user.key.isValid()) {
      return;
		}
		ByteBuffer buffer=StandardCharsets.UTF_8.encode(message+"\n");

		user.pendingOutput.add(buffer);//mandamos a mensagem para escrever

		user.key.interestOps(user.key.interestOps()|SelectionKey.OP_WRITE);//adicionamos o write
	}


	static private void processOutput(SelectionKey key) throws IOException{
		SocketChannel sc=(SocketChannel) key.channel();
		ClientData client=(ClientData) key.attachment();

		//vai mesmo enviar pra ele
		System.out.println("processando para: "+client.nickname);
		while(!client.pendingOutput.isEmpty()){
			ByteBuffer buffer=client.pendingOutput.peek();
			int written=sc.write(buffer);

			System.out.println("escrevi x bytes: "+written);

			if(buffer.hasRemaining()){
				return;//se ainda tem cenas para escrever so para
			}


			client.pendingOutput.remove();//se ja escreveu aquele buffer todo ele tira da fila
		}// so passa para baixo quando ja enviou tudo o que tinha a enviar
		if (client.closing && client.pendingOutput.isEmpty()) {
		    key.cancel();
		    sc.close();
		    return;
		}

		key.interestOps(key.interestOps()& ~SelectionKey.OP_WRITE);//remover a escrita
	}


	static private void takefromroom(ClientData client,String roomName){
		Set<ClientData> users=salas.get(roomName);
		if(users!=null){
		users.remove(client);

		if(users.isEmpty()){
			salas.remove(roomName);
		}
		}

		client.room="";
		client.state=ClientState.OUTSIDE;
	}



	static private void joinroom(ClientData client,String roomName){
		Set<ClientData> users=salas.computeIfAbsent(roomName,k->new HashSet<>());//ate e fixe esta cena 

		users.add(client);

		client.room=roomName;
		client.state=ClientState.INSIDE;
	}

	private static void broadcast(ClientData sender,String message){
		Set<ClientData> users=salas.get(sender.room);

		  String outgoingMessage=
			  "MESSAGE "+sender.nickname+" "+message;
		
		for(ClientData client:users){
			send2user(client,outgoingMessage);
		}
	}
	private static void broadcastToOthers(
		String roomName,
		ClientData excluded,
		String message) {

	    Set<ClientData> users = salas.get(roomName);
		if (users == null) {
			return;
		    }

	    for (ClientData user : users) {
		if (user != excluded) {
		    send2user(user, message);
		}
	    }
	}

	private static void detachClient(ClientData client) {

	    if (client == null || client.detached) {
		return;
	    }

	    client.detached = true;

	    if (client.state == ClientState.INSIDE) {
		String oldRoom = client.room;

		broadcastToOthers(oldRoom, client, "LEFT " + client.nickname);

		takefromroom(client, oldRoom);
	    }

	    if (!client.nickname.isEmpty()) {
			names.remove(client.nickname);
			if (usersByName.get(client.nickname) == client) {
				usersByName.remove(client.nickname);
			}
	    }
	}
}
