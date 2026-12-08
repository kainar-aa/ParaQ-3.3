-- Apply once as the table owner, after V002. All changes commit together.
BEGIN;
CREATE TABLE public.qor_migrations(version integer PRIMARY KEY, applied_at timestamptz NOT NULL DEFAULT now());
INSERT INTO public.qor_migrations(version) VALUES(3);
ALTER TABLE public.products ADD COLUMN low_threshold integer NOT NULL DEFAULT 5 CHECK(low_threshold BETWEEN 0 AND 1000000),
 ADD COLUMN ram varchar(40) NOT NULL DEFAULT '', ADD COLUMN description text NOT NULL DEFAULT '';
ALTER TABLE public.users ADD COLUMN language text CHECK(language IN ('kk','ru','en')), ADD COLUMN theme text CHECK(theme IN ('light','dark','system'));
ALTER TABLE public.orders ADD COLUMN fulfillment text NOT NULL DEFAULT 'delivery' CHECK(fulfillment IN ('pickup','delivery')),
 ADD COLUMN payment text NOT NULL DEFAULT 'cash' CHECK(payment IN ('cash','terminal')),
 ADD COLUMN comment varchar(400) NOT NULL DEFAULT '', ADD COLUMN request_id uuid, ADD COLUMN request_scope text, ADD COLUMN request_data jsonb;
CREATE UNIQUE INDEX orders_request_idx ON public.orders(request_scope,request_id);
CREATE TABLE public.order_history(id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,order_id bigint NOT NULL REFERENCES public.orders,status text NOT NULL,actor text NOT NULL,created_at timestamptz NOT NULL DEFAULT now());
CREATE INDEX order_history_lookup ON public.order_history(order_id,id);
INSERT INTO public.order_history(order_id,status,actor,created_at) SELECT id,status,'migration',updated_at FROM public.orders;
CREATE TABLE public.return_requests(id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,order_id bigint UNIQUE NOT NULL REFERENCES public.orders,reason varchar(300) NOT NULL,status text NOT NULL DEFAULT 'PENDING' CHECK(status IN ('PENDING','APPROVED','REJECTED','COMPLETED')),created_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE public.order_notes(id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,order_id bigint REFERENCES public.orders NOT NULL,actor text NOT NULL,body varchar(500) NOT NULL,created_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE public.notifications(id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,user_id bigint NOT NULL REFERENCES public.users,kind text NOT NULL,reference text NOT NULL DEFAULT '',created_at timestamptz NOT NULL DEFAULT now(),read_at timestamptz);
CREATE INDEX notices_user_idx ON public.notifications(user_id,id DESC);
CREATE TABLE public.inventory_movements(id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,product_id bigint NOT NULL REFERENCES public.products,operation text NOT NULL,stock_before integer NOT NULL,stock_after integer NOT NULL,reserved_before integer NOT NULL,reserved_after integer NOT NULL,damaged_before integer NOT NULL,damaged_after integer NOT NULL,reason text NOT NULL,actor text NOT NULL,created_at timestamptz NOT NULL DEFAULT now());
CREATE INDEX movements_product_idx ON public.inventory_movements(product_id,id DESC);
CREATE TABLE public.stock_commands(request_id uuid PRIMARY KEY,product_id bigint NOT NULL REFERENCES public.products,operation text NOT NULL,quantity integer NOT NULL,actor text NOT NULL,reason text NOT NULL);
CREATE TABLE public.customer_state(user_id bigint PRIMARY KEY REFERENCES public.users,cart jsonb NOT NULL DEFAULT '{}',favorites bigint[] NOT NULL DEFAULT '{}',recent bigint[] NOT NULL DEFAULT '{}');
CREATE TABLE public.customer_addresses(id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,user_id bigint NOT NULL REFERENCES public.users,label varchar(60) NOT NULL,address varchar(300) NOT NULL);
CREATE TABLE public.password_reset_requests(id uuid PRIMARY KEY,user_id bigint NOT NULL REFERENCES public.users,status text NOT NULL CHECK(status IN ('PENDING','APPROVED','REJECTED','COMPLETED','EXPIRED')),code_hash text,attempts integer NOT NULL DEFAULT 0 CHECK(attempts BETWEEN 0 AND 5),expires_at timestamptz NOT NULL,reason varchar(300) NOT NULL DEFAULT '',created_at timestamptz NOT NULL DEFAULT now(),version integer NOT NULL);
CREATE INDEX reset_queue_idx ON public.password_reset_requests(status,created_at);
CREATE TABLE public.conversations(id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,owner_id bigint NOT NULL REFERENCES public.users,target_role text NOT NULL CHECK(target_role IN ('MANAGER','WAREHOUSE')),order_id bigint REFERENCES public.orders,subject varchar(160) NOT NULL,closed boolean NOT NULL DEFAULT false,created_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE public.messages(id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,conversation_id bigint NOT NULL REFERENCES public.conversations,sender_id bigint NOT NULL REFERENCES public.users,body varchar(2000) NOT NULL,created_at timestamptz NOT NULL DEFAULT now());
CREATE INDEX messages_thread_idx ON public.messages(conversation_id,id);
CREATE TABLE public.thread_reads(user_id bigint REFERENCES public.users,conversation_id bigint REFERENCES public.conversations,last_id bigint NOT NULL,PRIMARY KEY(user_id,conversation_id));
CREATE TABLE public.report_archive(day date PRIMARY KEY,payload jsonb NOT NULL,created_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE public.user_sessions(id uuid PRIMARY KEY,user_id bigint NOT NULL REFERENCES public.users,version integer NOT NULL,started_at timestamptz NOT NULL DEFAULT now(),last_seen timestamptz NOT NULL DEFAULT now(),revoked boolean NOT NULL DEFAULT false);
CREATE INDEX active_session_idx ON public.user_sessions(user_id,last_seen) WHERE NOT revoked;
CREATE TABLE public.product_images(id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,product_id bigint NOT NULL REFERENCES public.products,content bytea NOT NULL CHECK(octet_length(content)<=3145728));
CREATE INDEX product_image_idx ON public.product_images(product_id,id);
REVOKE UPDATE(stock,damaged) ON public.products FROM qor_warehouse;
REVOKE INSERT ON public.users FROM qor_app;
ALTER TABLE public.users ALTER COLUMN role SET DEFAULT 'CUSTOMER';
GRANT INSERT(username,password_hash,full_name,phone,address) ON public.users TO qor_app;
GRANT UPDATE(language,theme) ON public.users TO qor_app;
GRANT UPDATE(ram,description,low_threshold),INSERT(ram,description,low_threshold) ON public.products TO qor_manager;
GRANT UPDATE(username,full_name,phone,address) ON public.users TO qor_manager;
GRANT SELECT ON public.order_history,public.return_requests TO qor_app,qor_manager,qor_warehouse;
GRANT SELECT ON public.inventory_movements TO qor_manager,qor_warehouse;
GRANT SELECT,INSERT ON public.order_notes TO qor_manager;
GRANT SELECT ON public.order_notes TO qor_warehouse;
GRANT SELECT,INSERT,UPDATE(status) ON public.return_requests TO qor_manager;
GRANT SELECT,INSERT,UPDATE,DELETE ON public.customer_addresses,public.customer_state,public.thread_reads TO qor_app;
GRANT SELECT,INSERT,UPDATE(closed) ON public.conversations TO qor_app;
GRANT SELECT,INSERT ON public.messages TO qor_app;
GRANT SELECT,INSERT,UPDATE(read_at),DELETE ON public.notifications TO qor_app;
GRANT SELECT,INSERT,UPDATE ON public.password_reset_requests TO qor_app,qor_manager;
GRANT SELECT,INSERT,UPDATE ON public.user_sessions TO qor_app;
GRANT SELECT,UPDATE(revoked) ON public.user_sessions TO qor_manager;
GRANT SELECT,INSERT ON public.report_archive TO qor_manager;
GRANT SELECT,INSERT,DELETE ON public.product_images TO qor_manager;
GRANT SELECT ON public.product_images TO qor_app;
GRANT USAGE ON SEQUENCE public.customer_addresses_id_seq,public.conversations_id_seq,public.messages_id_seq,public.notifications_id_seq TO qor_app;
GRANT USAGE ON SEQUENCE public.order_notes_id_seq,public.product_images_id_seq TO qor_manager;
GRANT SELECT ON ALL TABLES IN SCHEMA public TO qor_backup;
GRANT SELECT ON ALL SEQUENCES IN SCHEMA public TO qor_backup;

CREATE FUNCTION public.stock_move(p_id bigint,p_op text,p_qty int,p_key uuid) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
DECLARE p public.products%ROWTYPE; cmd public.stock_commands%ROWTYPE; who text:=current_setting('qor.actor',true); why text:=current_setting('qor.reason',true);
BEGIN
 IF coalesce(trim(why),'')='' OR coalesce(who,'')='' OR p_qty NOT BETWEEN 0 AND 1000000 OR (p_qty=0 AND p_op<>'count') THEN RAISE EXCEPTION 'invalid operation'; END IF;
 INSERT INTO public.stock_commands VALUES(p_key,p_id,p_op,p_qty,who,why) ON CONFLICT DO NOTHING;
 IF NOT FOUND THEN SELECT * INTO cmd FROM public.stock_commands WHERE request_id=p_key;
 IF (cmd.product_id,cmd.operation,cmd.quantity,cmd.actor,cmd.reason) IS DISTINCT FROM (p_id,p_op,p_qty,who,why) THEN RAISE EXCEPTION 'key conflict'; END IF; RETURN; END IF;
 SELECT * INTO STRICT p FROM public.products WHERE id=p_id FOR UPDATE;
 CASE p_op WHEN 'receive' THEN p.stock:=p.stock+p_qty; WHEN 'remove' THEN p.stock:=p.stock-p_qty;
 WHEN 'damage' THEN p.stock:=p.stock-p_qty;p.damaged:=p.damaged+p_qty;
 WHEN 'repair' THEN p.stock:=p.stock+p_qty;p.damaged:=p.damaged-p_qty; WHEN 'count' THEN p.stock:=p_qty;
 ELSE RAISE EXCEPTION 'unknown operation'; END CASE;
 PERFORM set_config('qor.operation',p_op,true);
 UPDATE public.products SET stock=p.stock,damaged=p.damaged WHERE id=p_id;
END $$;
REVOKE ALL ON FUNCTION public.stock_move(bigint,text,int,uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.stock_move(bigint,text,int,uuid) TO qor_warehouse;

CREATE FUNCTION public.record_inventory() RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
DECLARE op text:=coalesce(nullif(current_setting('qor.operation',true),''),'reserve');
BEGIN
 INSERT INTO public.inventory_movements(product_id,operation,stock_before,stock_after,reserved_before,reserved_after,damaged_before,damaged_after,reason,actor)
 VALUES(new.id,op,old.stock,new.stock,old.reserved,new.reserved,old.damaged,new.damaged,coalesce(current_setting('qor.reason',true),op),coalesce(current_setting('qor.actor',true),session_user));
 IF (new.stock-new.reserved<=new.low_threshold AND old.stock-old.reserved>new.low_threshold) OR (new.stock=new.reserved AND old.stock>old.reserved) THEN
 INSERT INTO public.notifications(user_id,kind,reference) SELECT id,'LOW_STOCK',new.sku FROM public.users WHERE role IN ('WAREHOUSE','MANAGER') AND active; END IF;
 RETURN new;
END $$;
REVOKE ALL ON FUNCTION public.record_inventory() FROM PUBLIC;
CREATE TRIGGER inventory_history AFTER UPDATE OF stock,reserved,damaged ON public.products FOR EACH ROW EXECUTE FUNCTION public.record_inventory();

CREATE FUNCTION public.check_price_reason() RETURNS trigger LANGUAGE plpgsql SET search_path=pg_catalog AS $$
BEGIN IF new.price<>old.price AND coalesce(trim(current_setting('qor.reason',true)),'')='' THEN RAISE EXCEPTION 'price reason required'; END IF; RETURN new; END $$;
CREATE TRIGGER price_reason BEFORE UPDATE OF price ON public.products FOR EACH ROW EXECUTE FUNCTION public.check_price_reason();

CREATE FUNCTION public.record_order() RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
BEGIN
 INSERT INTO public.order_history(order_id,status,actor) VALUES(new.id,new.status,coalesce(nullif(current_setting('qor.actor',true),''),session_user));
 INSERT INTO public.notifications(user_id,kind,reference) SELECT user_id,new.status,new.code FROM public.customers WHERE id=new.customer_id AND user_id IS NOT NULL;
 IF TG_OP='INSERT' THEN INSERT INTO public.notifications(user_id,kind,reference) SELECT id,'NEW',new.code FROM public.users WHERE active AND role IN('MANAGER','WAREHOUSE'); END IF;
 RETURN new;
END $$;
REVOKE ALL ON FUNCTION public.record_order() FROM PUBLIC;
CREATE TRIGGER order_events AFTER INSERT OR UPDATE OF status ON public.orders FOR EACH ROW EXECUTE FUNCTION public.record_order();

CREATE OR REPLACE FUNCTION public.advance_order(p_id bigint,p_next text,p_bad boolean DEFAULT false) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
DECLARE o public.orders%ROWTYPE; it record; dispatch boolean;
BEGIN
 SELECT * INTO STRICT o FROM public.orders WHERE id=p_id FOR UPDATE;
 dispatch:=o.status='READY' AND ((o.fulfillment='pickup' AND p_next='COMPLETED') OR (o.fulfillment='delivery' AND p_next='SHIPPED'));
 IF NOT (dispatch OR (o.status,p_next) IN (('NEW','PREPARING'),('PREPARING','READY'),('SHIPPED','COMPLETED')) OR (o.status IN ('NEW','PREPARING','READY') AND p_next='CANCELLED') OR (o.status='COMPLETED' AND p_next='RETURNED')) THEN RAISE EXCEPTION 'invalid transition'; END IF;
 IF p_next='RETURNED' THEN UPDATE public.return_requests SET status='COMPLETED' WHERE order_id=p_id AND status='APPROVED'; IF NOT FOUND THEN RAISE EXCEPTION 'return approval required'; END IF; END IF;
 PERFORM set_config('qor.operation',p_next,true);
 FOR it IN SELECT product_id,quantity FROM public.order_items WHERE order_id=p_id ORDER BY product_id LOOP
 IF dispatch THEN UPDATE public.products SET stock=stock-it.quantity,reserved=reserved-it.quantity WHERE id=it.product_id;
 ELSIF p_next='CANCELLED' THEN UPDATE public.products SET reserved=reserved-it.quantity WHERE id=it.product_id;
 ELSIF p_next='RETURNED' THEN UPDATE public.products SET stock=stock+CASE WHEN p_bad THEN 0 ELSE it.quantity END,damaged=damaged+CASE WHEN p_bad THEN it.quantity ELSE 0 END WHERE id=it.product_id; END IF;
 END LOOP;
 UPDATE public.orders SET status=p_next,updated_at=now() WHERE id=p_id;
 INSERT INTO public.audit_log(action,actor,db_user,old_value,new_value,reason) VALUES('ORDER',coalesce(current_setting('qor.actor',true),session_user),session_user,o.status,p_next,'#'||p_id);
END $$;

CREATE FUNCTION public.customer_order_action(p_id bigint,p_user bigint,p_op text,p_reason text) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
DECLARE s text;
BEGIN
 SELECT o.status INTO STRICT s FROM public.orders o JOIN public.customers c ON c.id=o.customer_id WHERE o.id=p_id AND c.user_id=p_user FOR UPDATE OF o;
 IF p_op='cancel' THEN PERFORM public.advance_order(p_id,'CANCELLED',false);
 ELSIF p_op='return' AND s='COMPLETED' AND length(trim(p_reason)) BETWEEN 1 AND 300 THEN INSERT INTO public.return_requests(order_id,reason) VALUES(p_id,p_reason);
 ELSE RAISE EXCEPTION 'invalid order action'; END IF;
END $$;
REVOKE ALL ON FUNCTION public.customer_order_action(bigint,bigint,text,text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.customer_order_action(bigint,bigint,text,text) TO qor_app;
-- A checkout is one privileged operation. The public connection cannot insert a forged order or line.
CREATE FUNCTION public.checkout(p_scope text,p_key uuid,p_user bigint,p_data jsonb,p_items jsonb) RETURNS TABLE(code text,total bigint) LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
DECLARE previous public.orders%ROWTYPE; cid bigint; oid bigint; it record; line_price bigint; amount bigint:=0; saved jsonb:='[]'::jsonb; payload jsonb:=jsonb_build_array(p_data,p_items);
BEGIN
 PERFORM pg_advisory_xact_lock(hashtextextended(p_scope||p_key::text,0));
 SELECT * INTO previous FROM public.orders o WHERE o.request_scope=p_scope AND o.request_id=p_key;
 IF FOUND THEN IF previous.request_data<>payload THEN RAISE EXCEPTION 'key conflict'; END IF;
 RETURN QUERY SELECT previous.code::text,previous.total; RETURN; END IF;
 IF jsonb_typeof(p_items)<>'array' OR jsonb_array_length(p_items) NOT BETWEEN 1 AND 100 THEN RAISE EXCEPTION 'invalid cart'; END IF;
 IF p_user IS NOT NULL AND NOT EXISTS(SELECT FROM public.users WHERE id=p_user AND active AND role='CUSTOMER') THEN RAISE EXCEPTION 'invalid customer'; END IF;
 FOR it IN SELECT * FROM jsonb_to_recordset(p_items) AS x(id bigint,quantity int) ORDER BY id LOOP
 line_price:=public.reserve_product(it.id,it.quantity);
 amount:=amount+line_price*it.quantity;
 saved:=saved||jsonb_build_object('id',it.id,'quantity',it.quantity,'price',line_price);
 END LOOP;
 INSERT INTO public.customers(user_id,full_name,phone,address) VALUES(p_user,p_data->>'name',p_data->>'phone',p_data->>'address') RETURNING id INTO cid;
 INSERT INTO public.orders(code,customer_id,total,fulfillment,payment,comment,request_scope,request_id,request_data)
 VALUES('QOR-'||upper(replace(gen_random_uuid()::text,'-','')),cid,amount,p_data->>'fulfillment',p_data->>'payment',p_data->>'comment',p_scope,p_key,payload) RETURNING id INTO oid;
 INSERT INTO public.order_items(order_id,product_id,product_name,quantity,unit_price)
 SELECT oid,p.id,p.name,x.quantity,x.price FROM jsonb_to_recordset(saved) AS x(id bigint,quantity int,price bigint) JOIN public.products p ON p.id=x.id;
 IF p_user IS NOT NULL THEN
 UPDATE public.customer_state c SET cart=coalesce((SELECT jsonb_object_agg(key,remaining) FROM
 (SELECT e.key,e.value::int-coalesce(x.quantity,0) remaining FROM jsonb_each_text(c.cart) e LEFT JOIN jsonb_to_recordset(p_items) AS x(id bigint,quantity int) ON x.id::text=e.key) q WHERE remaining>0),'{}') WHERE user_id=p_user;
 END IF;
 RETURN QUERY SELECT o.code::text,o.total FROM public.orders o WHERE o.id=oid;
END $$;
REVOKE INSERT ON public.orders,public.customers,public.order_items FROM qor_app;
REVOKE EXECUTE ON FUNCTION public.reserve_product(bigint,int) FROM qor_app;
REVOKE ALL ON FUNCTION public.checkout(text,uuid,bigint,jsonb,jsonb) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.checkout(text,uuid,bigint,jsonb,jsonb) TO qor_app;
CREATE FUNCTION public.protect_staff() RETURNS trigger LANGUAGE plpgsql SET search_path=pg_catalog AS $$
BEGIN
 IF session_user='qor_app' AND old.role<>'CUSTOMER' AND (new.password_hash,new.username,new.auth_version,new.phone,new.address,new.full_name) IS DISTINCT FROM (old.password_hash,old.username,old.auth_version,old.phone,old.address,old.full_name) THEN RAISE insufficient_privilege; END IF;
 RETURN new;
END $$;
CREATE TRIGGER protect_staff BEFORE UPDATE ON public.users FOR EACH ROW EXECUTE FUNCTION public.protect_staff();
CREATE INDEX orders_status_time ON public.orders(status,updated_at);
CREATE INDEX item_product ON public.order_items(product_id);
CREATE INDEX chat_role ON public.conversations(target_role,closed,id DESC);
CREATE TABLE public.guest_merges(user_id bigint REFERENCES public.users,merge_id uuid NOT NULL,PRIMARY KEY(user_id,merge_id));
GRANT INSERT,SELECT ON public.guest_merges TO qor_app;
CREATE TABLE public.guest_tickets(id uuid PRIMARY KEY,subject varchar(160) NOT NULL,body varchar(2000) NOT NULL,reply varchar(2000),created_at timestamptz NOT NULL DEFAULT now());
GRANT INSERT,SELECT ON public.guest_tickets TO qor_app;
GRANT SELECT,UPDATE(reply) ON public.guest_tickets TO qor_manager;
GRANT SELECT ON public.notifications TO qor_manager;
GRANT INSERT ON public.notifications TO qor_manager;
GRANT USAGE ON SEQUENCE public.notifications_id_seq TO qor_manager;
GRANT SELECT ON public.qor_migrations TO qor_manager;
GRANT SELECT ON public.guest_merges,public.guest_tickets TO qor_backup;
CREATE FUNCTION public.keep_manager() RETURNS trigger LANGUAGE plpgsql SET search_path=pg_catalog AS $$
BEGIN
 IF old.active AND old.role='MANAGER' AND (NOT new.active OR new.role<>'MANAGER' OR new.deleted_at IS NOT NULL) THEN
  PERFORM pg_advisory_xact_lock(80843205);
  IF NOT EXISTS(SELECT FROM public.users WHERE role='MANAGER' AND active AND deleted_at IS NULL AND id<>old.id) THEN RAISE EXCEPTION 'last active manager'; END IF;
 END IF; RETURN new;
END $$;
CREATE TRIGGER keep_last_manager BEFORE UPDATE ON public.users FOR EACH ROW EXECUTE FUNCTION public.keep_manager();
UPDATE public.products SET image='/img/iphone16promax.webp' WHERE sku='QOR-0001' AND name='iPhone 16 Pro Max' AND image='/img/phone-01.svg';
COMMIT;
