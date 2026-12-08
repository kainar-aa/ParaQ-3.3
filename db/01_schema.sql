-- For a new, empty database only. Create LOGIN roles first.
\set ON_ERROR_STOP on
BEGIN;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
CREATE TABLE users (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, username varchar(80) UNIQUE NOT NULL,
 password_hash text NOT NULL, full_name varchar(150) NOT NULL, phone varchar(32) NOT NULL DEFAULT '', address varchar(300) NOT NULL DEFAULT '',
 role varchar(20) NOT NULL CHECK(role IN ('MANAGER','WAREHOUSE','CUSTOMER')), active boolean NOT NULL DEFAULT true,
 auth_version integer NOT NULL DEFAULT 0, last_login timestamptz, created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE products (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, sku varchar(32) UNIQUE NOT NULL,
 name varchar(150) NOT NULL, brand varchar(60) NOT NULL, price bigint NOT NULL CHECK(price BETWEEN 1 AND 100000000),
 stock integer NOT NULL DEFAULT 0 CHECK(stock BETWEEN 0 AND 1000000), reserved integer NOT NULL DEFAULT 0 CHECK(reserved BETWEEN 0 AND stock),
 damaged integer NOT NULL DEFAULT 0 CHECK(damaged BETWEEN 0 AND 1000000),
 storage varchar(40) NOT NULL, color varchar(70) NOT NULL, display varchar(100) NOT NULL, chip varchar(100) NOT NULL,
 camera varchar(100) NOT NULL, os varchar(60) NOT NULL, image text NOT NULL DEFAULT '', source_url text NOT NULL DEFAULT '',
 active boolean NOT NULL DEFAULT true, created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE customers (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, user_id bigint REFERENCES users(id), full_name varchar(150) NOT NULL,
 phone varchar(32) NOT NULL, address varchar(300) NOT NULL, created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE orders (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, code varchar(40) UNIQUE NOT NULL,
 customer_id bigint NOT NULL REFERENCES customers(id), status varchar(24) NOT NULL DEFAULT 'NEW' CHECK(status IN ('NEW','PREPARING','READY','SHIPPED','COMPLETED','CANCELLED','RETURNED')),
 total bigint NOT NULL CHECK(total>0), created_at timestamptz NOT NULL DEFAULT now(), updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE order_items (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, order_id bigint NOT NULL REFERENCES orders(id), product_id bigint NOT NULL REFERENCES products(id),
 product_name varchar(150) NOT NULL, quantity integer NOT NULL CHECK(quantity>0), unit_price bigint NOT NULL CHECK(unit_price>0), UNIQUE(order_id,product_id)
);
CREATE TABLE audit_log (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, action varchar(40) NOT NULL, product_id bigint REFERENCES products(id),
 actor text NOT NULL, db_user text NOT NULL, old_value text, new_value text, reason text, created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE security_log (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, actor text NOT NULL, action text NOT NULL, detail text NOT NULL, created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX orders_customer_idx ON orders(customer_id);
CREATE INDEX audit_product_idx ON audit_log(product_id,created_at DESC);
CREATE INDEX customers_user_idx ON customers(user_id);
-- SECURITY DEFINER: the worker cannot forge or delete audit entries. session_user is the actual login role.
CREATE FUNCTION public.audit_product() RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public AS $$
DECLARE a text := COALESCE(NULLIF(current_setting('qor.actor',true),''),session_user::text); r text := NULLIF(current_setting('qor.reason',true),'');
BEGIN
 IF TG_OP='INSERT' THEN
  INSERT INTO public.audit_log(action,product_id,actor,db_user,new_value,reason) VALUES('PRODUCT_ADD',NEW.id,a,session_user,NEW.name,r);
 ELSE
  IF NEW.price IS DISTINCT FROM OLD.price THEN INSERT INTO public.audit_log(action,product_id,actor,db_user,old_value,new_value,reason) VALUES('PRICE',NEW.id,a,session_user,OLD.price::text,NEW.price::text,r); END IF;
  IF (NEW.stock,NEW.reserved,NEW.damaged) IS DISTINCT FROM (OLD.stock,OLD.reserved,OLD.damaged) THEN
   INSERT INTO public.audit_log(action,product_id,actor,db_user,old_value,new_value,reason) VALUES('STOCK',NEW.id,a,session_user,format('%s / %s / %s',OLD.stock,OLD.reserved,OLD.damaged),format('%s / %s / %s',NEW.stock,NEW.reserved,NEW.damaged),r); END IF;
  IF NEW.active IS DISTINCT FROM OLD.active THEN INSERT INTO public.audit_log(action,product_id,actor,db_user,old_value,new_value,reason) VALUES('ARCHIVE',NEW.id,a,session_user,OLD.active::text,NEW.active::text,r); END IF;
  IF (NEW.name,NEW.brand,NEW.storage,NEW.color,NEW.display,NEW.chip,NEW.camera,NEW.os,NEW.image,NEW.source_url) IS DISTINCT FROM (OLD.name,OLD.brand,OLD.storage,OLD.color,OLD.display,OLD.chip,OLD.camera,OLD.os,OLD.image,OLD.source_url) THEN INSERT INTO public.audit_log(action,product_id,actor,db_user,old_value,new_value,reason) VALUES('PRODUCT_EDIT',NEW.id,a,session_user,OLD.name,NEW.name,r); END IF;
 END IF;
 RETURN NEW;
END $$;
REVOKE ALL ON FUNCTION public.audit_product() FROM PUBLIC;
CREATE TRIGGER products_audit AFTER INSERT OR UPDATE ON products FOR EACH ROW EXECUTE FUNCTION public.audit_product();
-- Public checkout can reserve inventory ONLY via this narrowly scoped routine.
CREATE FUNCTION public.reserve_product(p_id bigint,p_quantity integer) RETURNS bigint LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public AS $$
DECLARE v_price bigint;
BEGIN
 IF p_quantity<=0 OR p_quantity>1000000 THEN RAISE EXCEPTION 'invalid quantity'; END IF;
 UPDATE public.products SET reserved=reserved+p_quantity WHERE id=p_id AND active AND stock-reserved>=p_quantity RETURNING price INTO v_price;
 IF NOT FOUND THEN RAISE EXCEPTION 'insufficient stock or inactive product' USING ERRCODE='P0001'; END IF;
 RETURN v_price;
END $$;
REVOKE ALL ON FUNCTION public.reserve_product(bigint,integer) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.reserve_product(bigint,integer) TO qor_app;
-- Order lifecycle is atomic, serialized by row lock. Only workers can release/ship/return stock.
CREATE FUNCTION public.advance_order(p_id bigint,p_next text,p_bad boolean DEFAULT false) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public AS $$
DECLARE s text; it record;
BEGIN
 SELECT status INTO s FROM public.orders WHERE id=p_id FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'order missing'; END IF;
 IF NOT ((s='NEW' AND p_next='PREPARING') OR (s='PREPARING' AND p_next='READY') OR (s='READY' AND p_next='SHIPPED') OR (s='SHIPPED' AND p_next='COMPLETED') OR (s IN ('NEW','PREPARING','READY') AND p_next='CANCELLED') OR (s='COMPLETED' AND p_next='RETURNED')) THEN RAISE EXCEPTION 'invalid status'; END IF;
 FOR it IN SELECT product_id,quantity FROM public.order_items WHERE order_id=p_id ORDER BY product_id LOOP
  IF p_next='CANCELLED' THEN UPDATE public.products SET reserved=reserved-it.quantity WHERE id=it.product_id;
  ELSIF p_next='SHIPPED' THEN UPDATE public.products SET stock=stock-it.quantity,reserved=reserved-it.quantity WHERE id=it.product_id;
  ELSIF p_next='RETURNED' THEN UPDATE public.products SET stock=stock+CASE WHEN p_bad THEN 0 ELSE it.quantity END,damaged=damaged+CASE WHEN p_bad THEN it.quantity ELSE 0 END WHERE id=it.product_id;
  END IF;
 END LOOP;
 UPDATE public.orders SET status=p_next,updated_at=now() WHERE id=p_id;
 INSERT INTO public.audit_log(action,actor,db_user,old_value,new_value,reason) VALUES('ORDER',COALESCE(NULLIF(current_setting('qor.actor',true),''),session_user),session_user,s,p_next,'#'||p_id);
END $$;
REVOKE ALL ON FUNCTION public.advance_order(bigint,text,boolean) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.advance_order(bigint,text,boolean) TO qor_warehouse;
GRANT USAGE ON SCHEMA public TO qor_app,qor_manager,qor_warehouse,qor_backup;
GRANT SELECT ON products TO qor_app,qor_manager,qor_warehouse;
GRANT SELECT,INSERT ON customers,orders,order_items TO qor_app;
GRANT SELECT ON customers,orders,order_items TO qor_manager,qor_warehouse;
GRANT SELECT,INSERT ON users TO qor_app;
GRANT UPDATE(password_hash,full_name,phone,address,auth_version,last_login) ON users TO qor_app;
GRANT SELECT,INSERT ON users TO qor_manager;
GRANT UPDATE(active,password_hash,auth_version) ON users TO qor_manager;
GRANT INSERT(sku,name,brand,price,storage,color,display,chip,camera,os,image,source_url,active) ON products TO qor_manager;
GRANT UPDATE(name,brand,price,storage,color,display,chip,camera,os,image,source_url,active) ON products TO qor_manager;
GRANT UPDATE(stock,damaged) ON products TO qor_warehouse;
GRANT SELECT ON audit_log TO qor_manager,qor_warehouse;
GRANT SELECT ON security_log TO qor_manager;
GRANT INSERT ON security_log TO qor_app;
GRANT USAGE,SELECT ON SEQUENCE users_id_seq,customers_id_seq,orders_id_seq,order_items_id_seq,security_log_id_seq TO qor_app;
GRANT USAGE,SELECT ON SEQUENCE users_id_seq,products_id_seq TO qor_manager;
GRANT SELECT ON ALL TABLES IN SCHEMA public TO qor_backup;
GRANT SELECT ON ALL SEQUENCES IN SCHEMA public TO qor_backup;
COMMIT;
