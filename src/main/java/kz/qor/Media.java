package kz.qor;

import static kz.qor.Api.*;

import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import javax.imageio.*;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
class Media {
  final Db db;

  Media(Db db) {
    this.db = db;
  }

  @GetMapping("/products/{id}/images")
  Object images(@PathVariable long id) {
    return db.app.queryForList(
        "SELECT i.id FROM product_images i JOIN products p ON p.id=i.product_id WHERE p.active AND"
            + " p.id=? ORDER BY i.id LIMIT 8",
        id);
  }

  @GetMapping(value = "/images/{id}", produces = "image/jpeg")
  ResponseEntity<byte[]> image(@PathVariable long id) {
    var r =
        db.app.query(
            "SELECT content FROM product_images i JOIN products p ON p.id=i.product_id WHERE"
                + " p.active AND i.id=?",
            (rs, n) -> rs.getBytes(1),
            id);
    if (r.isEmpty()) throw missing();
    return ResponseEntity.ok()
        .header("X-Content-Type-Options", "nosniff")
        .contentType(MediaType.IMAGE_JPEG)
        .body(r.getFirst());
  }

  @PostMapping("/manager/products/{id}/images")
  Object store(Authentication a, @PathVariable long id, @RequestParam MultipartFile file)
      throws IOException {
    if (file.isEmpty()
        || file.getSize() > 3145728
        || !Set.of("image/jpeg", "image/png").contains(Objects.toString(file.getContentType(), "")))
      throw bad("imageInvalid");
    byte[] jpeg;
    try (var stream = ImageIO.createImageInputStream(file.getInputStream())) {
      var readers = ImageIO.getImageReaders(stream);
      if (!readers.hasNext()) throw bad("imageInvalid");
      var reader = readers.next();
      try {
        reader.setInput(stream);
        String format = reader.getFormatName().toLowerCase(Locale.ROOT);
        if (!Set.of("jpeg", "png").contains(format)
            || !("image/" + format).equals(file.getContentType())) throw bad("imageInvalid");
        int w = reader.getWidth(0), h = reader.getHeight(0);
        if (w < 1 || h < 1 || (long) w * h > 12000000 || w > 8000 || h > 8000)
          throw bad("imageInvalid");
        var source = reader.read(0);
        double scale = Math.min(1d, 1600d / Math.max(w, h));
        var rgb =
            new BufferedImage(
                Math.max(1, (int) (w * scale)),
                Math.max(1, (int) (h * scale)),
                BufferedImage.TYPE_INT_RGB);
        var g = rgb.createGraphics();
        try {
          g.setColor(java.awt.Color.WHITE);
          g.fillRect(0, 0, rgb.getWidth(), rgb.getHeight());
          g.drawImage(source, 0, 0, rgb.getWidth(), rgb.getHeight(), null);
        } finally {
          g.dispose();
        }
        var out = new ByteArrayOutputStream();
        ImageIO.write(rgb, "jpeg", out);
        jpeg = out.toByteArray();
      } finally {
        reader.dispose();
      }
    } catch (javax.imageio.IIOException e) {
      throw bad("imageInvalid");
    }
    return db.write(
        db.manager,
        actor(a),
        "Product photo",
        () -> {
          one(db.manager, "SELECT id FROM products WHERE id=? FOR UPDATE", id);
          if (db.manager.queryForObject(
                  "SELECT count(*) FROM product_images WHERE product_id=?", Integer.class, id)
              >= 8) throw bad("imageLimit");
          return one(
              db.manager,
              "INSERT INTO product_images(product_id,content) VALUES(?,?) RETURNING id",
              id,
              jpeg);
        });
  }

  @DeleteMapping("/manager/products/{id}/images/{image}")
  Object delete(@PathVariable long id, @PathVariable long image) {
    db.manager.update("DELETE FROM product_images WHERE product_id=? AND id=?", id, image);
    return ok();
  }

  @GetMapping("/manager/products/{id}/images")
  Object all(@PathVariable long id) {
    return db.manager.queryForList(
        "SELECT id FROM product_images WHERE product_id=? ORDER BY id", id);
  }
}
