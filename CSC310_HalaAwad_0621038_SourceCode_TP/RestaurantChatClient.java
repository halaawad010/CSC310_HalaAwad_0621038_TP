import javax.swing.*;               
import java.awt.*;                  
import java.awt.event.*;           
import java.io.*;                  
import java.net.*;                 

public class RestaurantChatClient {
    private JFrame frame;             // Main window
    private JTextArea chatArea;       // Displays chat messages
    private JTextField inputField;    // Text field to type user messages
    private JButton sendButton;       // Button to send the message
    private Socket socket;            // Socket to connect to the server
    private PrintWriter out;          // To send messages to the server
    private BufferedReader in;        // To receive messages from the server

    // Constructor - sets up GUI and connects to server
    public RestaurantChatClient(String serverAddress, int port) {
        frame = new JFrame("NetBot - Restaurant Chatbot");

        // Create chat display area
        chatArea = new JTextArea(20, 50);
        chatArea.setEditable(false);                 
        chatArea.setLineWrap(true);                  
        chatArea.setWrapStyleWord(true);              

        // Scrollable pane for chat area
        JScrollPane scrollPane = new JScrollPane(chatArea);
        scrollPane.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS);

        // Input panel with text field and send button
        inputField = new JTextField(40);
        sendButton = new JButton("Send");
        JPanel panel = new JPanel();
        panel.add(inputField);
        panel.add(sendButton);

        // Add components to the frame
        frame.setLayout(new BorderLayout());
        frame.add(scrollPane, BorderLayout.CENTER);
        frame.add(panel, BorderLayout.SOUTH);

        // When "Send" button or Enter is pressed, send the message
        sendButton.addActionListener(e -> sendMessage());
        inputField.addActionListener(e -> sendMessage());

        // Set up the main window
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);  
        frame.pack();                                          
        frame.setLocationRelativeTo(null);                     
        frame.setVisible(true);                                

        try {
            // Connect to the server at the given address and port
            socket = new Socket(serverAddress, port);

            // Output stream to send data to server
            out = new PrintWriter(socket.getOutputStream(), true);

            // Input stream to receive data from server
            in = new BufferedReader(new InputStreamReader(socket.getInputStream()));

            // Thread that continuously listens for messages from server
            new Thread(() -> {
                String response;
                try {
                    while ((response = in.readLine()) != null) {
                        chatArea.append("Bot: " + response + "\n");  // Show bot response
                    }
                } catch (IOException e) {
                    chatArea.append("Connection closed.\n");        // Handle disconnection
                }
            }).start();

        } catch (IOException ex) {
            chatArea.append("Unable to connect to server: " + ex.getMessage() + "\n");
        }
    }

    // Sends the user's message to the server
    private void sendMessage() {
        String message = inputField.getText().trim();  
        if (!message.isEmpty()) {
            chatArea.append("You: " + message + "\n"); 
            out.println(message);                      
            inputField.setText("");                    
        }
    }

    // Main method to start the client
    public static void main(String[] args) {
        // Use SwingUtilities to safely run GUI code on the Event Dispatch Thread
        SwingUtilities.invokeLater(() -> new RestaurantChatClient("localhost", 5051));
    }
}
