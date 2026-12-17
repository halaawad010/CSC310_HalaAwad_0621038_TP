import java.io.*;
import java.net.*;
import java.util.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

//Entry point of the program — the server class
public class RestaurantChatServer {
 public static void main(String[] args) throws IOException {
     // Create a server socket on port 5050
     ServerSocket serverSocket = new ServerSocket(5051);
     System.out.println("Restaurant Chatbot Server started on port 5050...");

     // Continuously listen for incoming client connections
     while (true) {
         // Accept a new client connection
         Socket clientSocket = serverSocket.accept();
         // Handle the client in a new thread using ClientHandler
         new ClientHandler(clientSocket).start();
     }
 }
}

//This class handles the interaction between the server and one connected client
class ClientHandler extends Thread {
 private Socket socket;                 // Represents the client's connection
 private BufferedReader in;            // Reads input from the client
 private PrintWriter out;              // Sends output to the client

 // Maps to store the user's current order and calculate total prices
 private final Map<String, Integer> orderQuantities = new HashMap<>();
 private final Map<String, Double> orderPrices = new HashMap<>();

 // Files for storing confirmed orders and reservations
 private final File orderFile = new File("orders.txt");
 private final File reservationFile = new File("reservations.txt");

 // Reservation-related variables to track progress
 private String reservationDetails = "";
 private String lastConfirmationNumber = null;
 private String tempReservationSlot = "";
 private String pendingName = "";
 private String pendingPhone = "";
 private String pendingConfirmationCode = "";

 // Flags to track what kind of information the bot is waiting for
 private boolean awaitingName = false;
 private boolean awaitingPhone = false;
 private boolean awaitingCancelCode = false;
 private boolean awaitingChangeCode = false;
 private boolean awaitingChangeDate = false;
 private boolean awaitingChangeTime = false;

 private String pendingChangeDate = "";  // Temporarily stores new date for changing reservation

 // Predefined menu items organized by category
 private final Map<String, String[]> menu = Map.of(
     "main", new String[]{"🍔 Burger - $5.99", "🍕 Pizza - $8.99", "🥗 Salad - $4.99"},
     "drinks", new String[]{"🥤 Coke - $1.99", "🍊 Orange Juice - $2.99", "💧 Water - $0.99"},
     "desserts", new String[]{"🍦 Ice Cream - $3.99", "🍰 Cheesecake - $4.49", "🥧 Apple Pie - $3.49"}
 );

 // Price lookup table for each item (lowercase names only)
 private final Map<String, Double> prices = Map.ofEntries(
     Map.entry("burger", 5.99),
     Map.entry("pizza", 8.99),
     Map.entry("salad", 4.99),
     Map.entry("coke", 1.99),
     Map.entry("orange juice", 2.99),
     Map.entry("water", 0.99),
     Map.entry("ice cream", 3.99),
     Map.entry("cheesecake", 4.49),
     Map.entry("apple pie", 3.49)
 );

 // Constructor: initializes the client socket and input/output streams
 public ClientHandler(Socket socket) throws IOException {
     this.socket = socket;
     in = new BufferedReader(new InputStreamReader(socket.getInputStream()));  // read from client
     out = new PrintWriter(socket.getOutputStream(), true);                    // write to client
 }

 // This method runs when the thread starts — handles all client interaction
 public void run() {
     // Display welcome message and instructions to the user
     out.println("👋 Welcome to NetBot - Your Restaurant Assistant!");
     out.println("Type:");
     out.println("🧾 'menu' to view food options");
     out.println("📅 'make a reservation' to book a table");
     out.println("❌ 'cancel reservation' to cancel with a confirmation code");
     out.println("🔁 'change reservation' to reschedule an existing booking");
     out.println();

     String input;

     try {
         // Continuously read and process client input
         while ((input = in.readLine()) != null) {
             input = input.trim().toLowerCase();  // Normalize input for easier matching
             boolean handled = false;             // Used to track whether input was processed

             // === Cancel Reservation Step 1: Ask for confirmation code ===
             if (input.equals("cancel reservation")) {
                 out.println("Please enter your reservation confirmation code:");
                 awaitingCancelCode = true; // Next input will be the code
                 continue; // Move to next iteration
             }


          // === Cancel Reservation: Awaiting Confirmation Code ===
             if (awaitingCancelCode) {
                 String code = input.trim().toUpperCase(); // Get the code entered by the user
                 // Try to remove the reservation with this code
                 if (removeReservationByCode(code)) {
                     out.println("✅ Reservation with confirmation code " + code + " has been canceled.");
                 } else {
                     out.println("❌ Could not find a reservation with confirmation code: " + code);
                 }
                 awaitingCancelCode = false; // Reset state
                 continue;
             }

             // === Start Change Reservation Process ===
             if (input.equals("change reservation")) {
                 out.println("Please enter your reservation confirmation code:");
                 awaitingChangeCode = true; // Prepare to get confirmation code
                 continue;
             }

             // === Awaiting Confirmation Code to Change Reservation ===
             if (awaitingChangeCode) {
                 pendingConfirmationCode = input.trim().toUpperCase(); // Save code
                 out.println("Please enter the new reservation date (e.g., 14/04/2025):");
                 awaitingChangeCode = false;
                 awaitingChangeDate = true;
                 continue;
             }

             // === Awaiting New Date for Change ===
             if (awaitingChangeDate) {
                 pendingChangeDate = input.trim(); // Save the new date
                 out.println("Please enter the new reservation time (e.g., 8pm):");
                 awaitingChangeDate = false;
                 awaitingChangeTime = true;
                 continue;
             }

             // === Awaiting New Time for Change ===
             if (awaitingChangeTime) {
                 String newTime = input.trim();
                 String newSlot = newTime + " on " + pendingChangeDate; // Combine time + date

                 // Check if the new slot is available
                 if (checkReservationAvailability(newSlot)) {
                     // Try updating the reservation with new time
                     if (updateReservationTimeByCode(pendingConfirmationCode, newSlot)) {
                         out.println("🔁 Reservation updated successfully.");
                     } else {
                         out.println("❌ Could not find a reservation with confirmation code: " + pendingConfirmationCode);
                     }
                 } else {
                     out.println("❌ Sorry, that time slot is fully booked.");
                 }

                 awaitingChangeTime = false; // Reset change state
                 continue;
             }

             // === Make a New Reservation - Step 1: Instruction ===
             if (input.equals("make a reservation")) {
                 out.println("To make a reservation, type something like:");
                 out.println("\"Reserve a table for 2 at 7pm on 13/04/2025\"");
                 continue;
             }

             // === Make a New Reservation - Step 2: Parse Request ===
             if (input.contains("reserve") && input.contains("table")) {
                 reservationDetails = parseReservation(input); // Try to parse time/people/date
                 if (reservationDetails.isEmpty()) {
                     out.println("⚠️ Couldn't understand your reservation. Please use format like:");
                     out.println("\"Reserve a table for 2 at 7pm on 13/04/2025\"");
                     continue;
                 }
                 tempReservationSlot = reservationDetails; // Save temporary slot
                 out.println("Please enter your full name:"); // Ask for user name
                 awaitingName = true;
                 continue;
             }

             // === Reservation Step 3: Awaiting Name ===
             if (awaitingName) {
                 pendingName = input.trim(); // Save user name
                 out.println("Thanks " + pendingName + "! Now please enter your phone number:");
                 awaitingName = false;
                 awaitingPhone = true;
                 continue;
             }

             // === Reservation Step 4: Awaiting Phone Number ===
             if (awaitingPhone) {
                 pendingPhone = input.trim(); // Save phone number
                 // Check if the reservation slot is available
                 if (checkReservationAvailability(tempReservationSlot)) {
                     String timestamp = getCurrentTimestamp(); // Get timestamp of booking
                     saveReservationToFile(pendingName, pendingPhone, tempReservationSlot, timestamp); // Save reservation to file
                     String confirmationCode = generateReservationCode(pendingName, pendingPhone); // Generate confirmation code

                     // Show success message to user
                     out.println("✅ Reservation confirmed for " + pendingName + " at " + tempReservationSlot);
                     out.println("📌 Confirmation Code: " + confirmationCode);
                     out.println("📅 Save this info to manage your reservation.");
                     out.println();
                     out.println("To cancel later, type: cancel reservation");
                     out.println("To change the date/time, type: change reservation");
                     out.println("Do you need anything else?");
                 } else {
                     out.println("❌ Sorry, we are fully booked for " + tempReservationSlot);
                 }
                 awaitingPhone = false;
                 tempReservationSlot = ""; // Clear temp slot
                 continue;
             }

             // === Show Full Menu ===
             if (input.equals("menu")) {
                 out.println("🍽️ Full Menu:");
                 out.println("Main Menu:\n" + String.join("\n", menu.get("main")));
                 out.println("Drinks Menu:\n" + String.join("\n", menu.get("drinks")));
                 out.println("Desserts Menu:\n" + String.join("\n", menu.get("desserts")));
                 out.println("To order, type the item name and quantity. Example: '2 pizzas' or '1 coke'");
                 continue;
             }

             // === Show Only Main Items ===
             if (input.contains("main")) {
                 out.println("Main Menu:\n" + String.join("\n", menu.get("main")));
                 continue;
             }

             // === Show Only Drinks ===
             if (input.contains("drinks")) {
                 out.println("Drinks Menu:\n" + String.join("\n", menu.get("drinks")));
                 continue;
             }

             // === Show Only Desserts ===
             if (input.contains("dessert")) {
                 out.println("Desserts Menu:\n" + String.join("\n", menu.get("desserts")));
                 continue;
             }
             
          // --- Cancel entire order ---
             if (input.contains("cancel order")) {
                 // If an order was previously confirmed, remove it from the file using the confirmation number
                 if (lastConfirmationNumber != null) {
                     removeOrderFromFile(lastConfirmationNumber);
                     out.println("Your confirmed order with Confirmation Number " + lastConfirmationNumber + " has been removed from the system.");
                     lastConfirmationNumber = null;
                 } else {
                     // If the order wasn't confirmed, just notify the user
                     out.println("Order cancelled. No confirmation was recorded.");
                 }

                 // Clear any current items from the in-memory order
                 orderQuantities.clear();
                 orderPrices.clear();
                 continue;
             }

             // --- Cancel/remove specific item from the order ---
             if (input.contains("cancel") || input.contains("remove") || input.contains("delete")) {
                 String[] words = input.split(" ");
                 int qtyToCancel = 1; // Default quantity to cancel
                 String itemToCancel = "";

                 // Look for a number in the input (e.g., "cancel 2 pizzas")
                 for (String word : words) {
                     if (word.matches("\\d+")) qtyToCancel = Integer.parseInt(word);
                 }

                 // Look for a valid item name in the input
                 for (String word : words) {
                     String normalized = normalizeItem(word); // Remove plural "s" if needed
                     if (prices.containsKey(normalized)) {
                         itemToCancel = normalized;
                         break;
                     }
                 }

                 // If no valid item was found
                 if (itemToCancel.isEmpty()) {
                     out.println("Item not found to cancel.");
                     continue;
                 }

                 int currentQty = orderQuantities.getOrDefault(itemToCancel, 0);
                 if (currentQty == 0) {
                     out.println("You haven't ordered any " + itemToCancel + ".");
                 } else if (qtyToCancel >= currentQty) {
                     // Remove the item completely
                     orderQuantities.remove(itemToCancel);
                     orderPrices.remove(itemToCancel);
                     out.println("Removed all " + itemToCancel + " from your order.");
                 } else {
                     // Remove only part of the quantity
                     orderQuantities.put(itemToCancel, currentQty - qtyToCancel);
                     orderPrices.put(itemToCancel, prices.get(itemToCancel) * (currentQty - qtyToCancel));
                     out.println("Removed " + qtyToCancel + " " + itemToCancel + "(s) from your order.");
                 }

                 // Suggest next actions
                 out.println("Would you like anything else? Or do you want to confirm your order?");
                 continue;
             }

             // --- Display order summary (without confirming it yet) ---
             if (input.contains("order summary")) {
                 if (orderQuantities.isEmpty()) {
                     out.println("You haven't ordered anything yet.");
                 } else {
                     out.println("🧾 Your Order Summary:");
                     double total = 0;

                     // List all items with quantities and line prices
                     for (String item : orderQuantities.keySet()) {
                         int qty = orderQuantities.get(item);
                         double price = prices.get(item);
                         double lineTotal = qty * price;
                         total += lineTotal;
                         out.println("- " + item + " x" + qty + " ($" + String.format("%.2f", lineTotal) + ")");
                     }

                     // Display total amount
                     out.println("Total: $" + String.format("%.2f", total));
                     out.println("Would you like anything else? Or do you want to confirm your order?");
                 }
                 continue;
             }

             // --- Confirm and finalize the order ---
             if (input.contains("confirm order")) {
                 if (orderQuantities.isEmpty()) {
                     out.println("You haven't ordered anything yet.");
                 } else {
                     double total = 0;
                     String confirmationNumber = generateConfirmationNumber(); // Generate unique order ID
                     String orderTime = getCurrentTimestamp();
                     lastConfirmationNumber = confirmationNumber; // Save it for canceling if needed

                     out.println("🧾 Your Order Summary:");
                     for (String item : orderQuantities.keySet()) {
                         int qty = orderQuantities.get(item);
                         double price = prices.get(item);
                         double lineTotal = qty * price;
                         total += lineTotal;
                         out.println("- " + item + " x" + qty + " ($" + String.format("%.2f", lineTotal) + ")");
                     }

                     // Final confirmation message
                     out.println("Total: $" + String.format("%.2f", total));
                     out.println("📅 Order Time: " + orderTime);
                     out.println("✅ Your order has been confirmed!");
                     out.println("📦 Confirmation Number: " + confirmationNumber);

                     // Save the order details to a file
                     saveOrderToFile(total, confirmationNumber, orderTime);
                 }
                 continue;
             }

             // --- Add new item to the order ---
             for (String item : prices.keySet()) {
                 if (input.contains(item)) {
                     int quantity = 1;
                     String[] words = input.split(" ");

                     // Look for a quantity number in the input
                     for (String word : words) {
                         try {
                             quantity = Integer.parseInt(word);
                             break;
                         } catch (NumberFormatException ignored) {}
                     }

                     // Update the quantity and price map
                     orderQuantities.put(item, orderQuantities.getOrDefault(item, 0) + quantity);
                     orderPrices.put(item, prices.get(item) * orderQuantities.get(item));

                     // Confirm addition to user
                     out.println("✅ Added to your order: " + quantity + " " + item + (quantity > 1 ? "s" : ""));
                     out.println("Good choice! Would you like anything else? Or do you want to confirm your order?");
                     out.println("You can also type 'order summary' to review, 'cancel item name' to delete items like 'cancel 1 pizza', or 'cancel order' to cancel everything.");
                     handled = true;
                     break;
                 }
             }

             if (handled) continue;

             // --- Basic polite reply ---
             if (input.contains("thanks") || input.contains("thank you")) {
                 out.println("You're welcome! Enjoy your meal.");
                 continue;
             }

             // --- Fallback for unknown input ---
             out.println("Sorry, I didn't understand that. Type 'menu', 'drinks', 'desserts', 'make a reservation', 'cancel reservation', or 'change reservation'.");
            }
        } catch (IOException e) {
            System.out.println("Client disconnected.");
        }
    }

//Removes plural endings from item names (e.g., "burgers" -> "burger", "pies" -> "pie")
//Helps match input with known menu items
private String normalizeItem(String word) {
  if (word.endsWith("es")) return word.substring(0, word.length() - 2);
  if (word.endsWith("s")) return word.substring(0, word.length() - 1);
  return word;
}

//Generates a random 6-digit order confirmation number with prefix "ORD"
private String generateConfirmationNumber() {
  return "ORD" + (100000 + new Random().nextInt(900000));
}

//Generates a reservation confirmation code using the user's last name and last 4 digits of their phone number
private String generateReservationCode(String fullName, String phone) {
  String[] parts = fullName.trim().split(" ");
  String lastName = parts.length > 1 ? parts[parts.length - 1] : parts[0];
  String last4 = phone.length() >= 4 ? phone.substring(phone.length() - 4) : phone;
  return lastName.toUpperCase() + last4;
}

//Returns the current date and time as a formatted string (e.g., 2025-04-13 15:30:00)
private String getCurrentTimestamp() {
  return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
}

//Saves the confirmed order into a text file with order details and total price
private void saveOrderToFile(double total, String confirmationNumber, String orderTime) {
  try (PrintWriter writer = new PrintWriter(new FileWriter(orderFile, true))) {
      writer.println("Confirmation Number: " + confirmationNumber);
      writer.println("Order Time: " + orderTime);
      writer.println("Order Summary:");
      for (String item : orderQuantities.keySet()) {
          int qty = orderQuantities.get(item);
          double unitPrice = prices.get(item);
          double lineTotal = qty * unitPrice;
          writer.println("- " + item + " x" + qty + " ($" + String.format("%.2f", lineTotal) + ")");
      }
      writer.println("Total: $" + String.format("%.2f", total));
      writer.println("------------------------");
  } catch (IOException e) {
      System.out.println("Failed to save order: " + e.getMessage());
  }
}

//Removes an order from the order file by confirmation number
private void removeOrderFromFile(String confirmationNumber) {
  try {
      File tempFile = new File("temp_orders.txt");
      BufferedReader reader = new BufferedReader(new FileReader(orderFile));
      PrintWriter writer = new PrintWriter(new FileWriter(tempFile));

      String line;
      boolean skip = false;

      while ((line = reader.readLine()) != null) {
          if (line.equals("Confirmation Number: " + confirmationNumber)) {
              skip = true; // Start skipping until separator is found
          }

          if (!skip) {
              writer.println(line);
          }

          if (skip && line.equals("------------------------")) {
              skip = false; // Stop skipping
          }
      }

      reader.close();
      writer.close();

      if (!orderFile.delete() || !tempFile.renameTo(orderFile)) {
          System.out.println("Failed to update order file.");
      }
  } catch (IOException e) {
      System.out.println("Error removing order from file: " + e.getMessage());
  }
}

//Saves a new reservation to the reservation file
private void saveReservationToFile(String name, String phone, String details, String timestamp) {
  String confirmationCode = generateReservationCode(name, phone);
  try (PrintWriter writer = new PrintWriter(new FileWriter(reservationFile, true))) {
      writer.println("Reservation made at: " + timestamp);
      writer.println("Name: " + name);
      writer.println("Phone: " + phone);
      writer.println("Confirmation Code: " + confirmationCode);
      writer.println("Details: " + details);
      writer.println("------------------------");
  } catch (IOException e) {
      System.out.println("Error saving reservation: " + e.getMessage());
  }
}

//Checks how many reservations already exist for the same slot (e.g., 7pm on 14/04/2025)
//Returns true if fewer than 20 tables are booked
private boolean checkReservationAvailability(String slot) {
  int count = 0;
  try (BufferedReader reader = new BufferedReader(new FileReader(reservationFile))) {
      String line;
      while ((line = reader.readLine()) != null) {
          if (line.toLowerCase().contains(slot.toLowerCase())) {
              count++;
          }
      }
  } catch (IOException e) {
      System.out.println("Error reading reservations: " + e.getMessage());
  }
  return count < 20;
}

//Parses reservation input like: "Reserve a table for 2 at 7pm on 13/04/2025"
//Extracts number of people, time, and date
private String parseReservation(String input) {
  String people = "", time = "", date = "";
  String[] tokens = input.toLowerCase().split(" ");
  for (int i = 0; i < tokens.length; i++) {
      if (tokens[i].equals("for") && i + 1 < tokens.length) people = tokens[i + 1];
      if (tokens[i].matches("\\d{1,2}(am|pm)")) time = tokens[i];
      if (tokens[i].equals("on") && i + 1 < tokens.length) date = tokens[i + 1];
  }
  if (people.isEmpty() || time.isEmpty()) return "";
  if (date.isEmpty()) date = LocalDate.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
  return people + " people at " + time + " on " + date;
}

//Cancels a reservation by confirmation code
private boolean removeReservationByCode(String confirmationCode) {
  File tempFile = new File("temp_reservations.txt");
  boolean found = false;

  try (BufferedReader reader = new BufferedReader(new FileReader(reservationFile));
       PrintWriter writer = new PrintWriter(new FileWriter(tempFile))) {
      String line;
      List<String> block = new ArrayList<>();
      while ((line = reader.readLine()) != null) {
          block.add(line);
          if (line.equals("------------------------")) {
              // Check if this block contains the matching confirmation code
              boolean matches = block.stream().anyMatch(l -> l.contains(confirmationCode));
              if (matches) {
                  found = true; // Skip writing this block
              } else {
                  for (String b : block) writer.println(b); // Write the block to temp file
              }
              block.clear();
          }
      }
  } catch (IOException e) {
      System.out.println("Error during cancel: " + e.getMessage());
  }

  return reservationFile.delete() && tempFile.renameTo(reservationFile) && found;
}

//Updates the reservation time (slot) for a specific confirmation code
private boolean updateReservationTimeByCode(String confirmationCode, String newSlot) {
  File tempFile = new File("temp_reservations.txt");
  boolean updated = false;

  try (BufferedReader reader = new BufferedReader(new FileReader(reservationFile));
       PrintWriter writer = new PrintWriter(new FileWriter(tempFile))) {

      String line;
      List<String> block = new ArrayList<>();

      while ((line = reader.readLine()) != null) {
          block.add(line);

          if (line.equals("------------------------")) {
              // Check if this block matches the confirmation code
              boolean matches = block.stream().anyMatch(l -> l.contains(confirmationCode));
              if (matches) {
                  updated = true;

                  // Replace the line with updated slot info
                  for (int i = 0; i < block.size(); i++) {
                      if (block.get(i).startsWith("Details:")) {
                          String oldDetails = block.get(i);
                          String people = extractPeople(oldDetails); // Keep same number of people
                          block.set(i, "Details: " + people + " at " + newSlot);
                      }
                  }
              }

              // Write the (possibly updated) block to the file
              for (String b : block) writer.println(b);
              block.clear();
          }
      }
  } catch (IOException e) {
      System.out.println("Error during change: " + e.getMessage());
  }

  return reservationFile.delete() && tempFile.renameTo(reservationFile) && updated;
}

//Extracts the number of people from a reservation details line
//For example: "2 people at 7pm on 14/04/2025" -> "2 people"
private String extractPeople(String detailsLine) {
  try {
      String[] parts = detailsLine.split(" ");
      return parts[0] + " people";
  } catch (Exception e) {
      return "unknown people";
  }
  }
}
