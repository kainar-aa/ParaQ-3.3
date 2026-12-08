package kz.qor;

import static kz.qor.Api.bad;

import java.util.*;

record CheckoutRequest(
    UUID request_id,
    String full_name,
    String phone,
    String address,
    String fulfillment,
    String payment,
    String comment,
    List<Item> items) {
  record Item(long id, int quantity) {}

  Map<String, String> validated() {
    if (request_id == null
        || !List.of("delivery", "pickup").contains(Objects.toString(fulfillment, ""))
        || !List.of("terminal", "cash").contains(Objects.toString(payment, "")))
      throw bad("invalid");
    String name = checked(full_name, 150, true),
        location = checked(address, 300, "delivery".equals(fulfillment));
    return Map.of(
        "name",
        name,
        "phone",
        Api.phone(Map.of("phone", Objects.toString(phone, ""))),
        "address",
        location,
        "fulfillment",
        fulfillment,
        "payment",
        payment,
        "comment",
        checked(comment, 400, false));
  }

  static String checked(String v, int max, boolean required) {
    String s = Objects.toString(v, "").trim();
    if (s.length() > max || required && s.isBlank()) throw bad("invalid");
    return s;
  }

  List<Item> normalizedItems() {
    if (items == null || items.isEmpty() || items.size() > 100) throw bad("invalidCart");
    var byId = new TreeMap<Long, Integer>();
    for (var item : items) {
      if (item == null || item.id < 1 || item.quantity < 1 || item.quantity > 1000000)
        throw bad("invalidCart");
      byId.merge(item.id, item.quantity, Integer::sum);
    }
    return byId.entrySet().stream().map(e -> new Item(e.getKey(), e.getValue())).toList();
  }
}
