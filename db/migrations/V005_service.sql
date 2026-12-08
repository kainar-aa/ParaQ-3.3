BEGIN;
INSERT INTO public.qor_migrations(version) VALUES(5);
CREATE UNIQUE INDEX users_login_folded ON public.users(lower(username));
ALTER TABLE public.products ADD COLUMN warranty varchar(240) NOT NULL DEFAULT '', ADD COLUMN box_contents varchar(300) NOT NULL DEFAULT '';
GRANT UPDATE(warranty,box_contents),INSERT(warranty,box_contents) ON public.products TO qor_manager;
ALTER TABLE public.orders ADD COLUMN example_order boolean NOT NULL DEFAULT false;
UPDATE public.orders o SET example_order=true FROM public.customers c WHERE c.id=o.customer_id AND o.code='QOR-DEMO-'||c.id AND c.full_name='Demo customer '||c.id;
CREATE OR REPLACE VIEW public.product_sales AS SELECT i.product_id,sum(i.quantity) sold FROM public.order_items i JOIN public.orders o ON o.id=i.order_id WHERE o.status='COMPLETED' AND NOT o.example_order GROUP BY i.product_id;
CREATE FUNCTION public.manager_cancel(p_order bigint,p_reason text) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
BEGIN
 IF coalesce(length(trim(p_reason)),0) NOT BETWEEN 1 AND 300 THEN RAISE EXCEPTION 'reason required'; END IF;
 PERFORM public.advance_order(p_order,'CANCELLED',false);
 INSERT INTO public.order_notes(order_id,actor,body) VALUES(p_order,coalesce(current_setting('qor.actor',true),session_user),p_reason);
END $$;
REVOKE ALL ON FUNCTION public.manager_cancel(bigint,text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.manager_cancel(bigint,text) TO qor_manager;
CREATE FUNCTION public.receive_return(p_order bigint,p_condition jsonb) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
DECLARE s text;it record;broken int; who text:=coalesce(current_setting('qor.actor',true),session_user);
BEGIN
 SELECT status INTO STRICT s FROM public.orders WHERE id=p_order FOR UPDATE;
 IF s<>'COMPLETED' OR jsonb_typeof(p_condition)<>'object' THEN RAISE EXCEPTION 'invalid return'; END IF;
 UPDATE public.return_requests SET status='COMPLETED' WHERE order_id=p_order AND status='APPROVED';
 IF NOT FOUND THEN RAISE EXCEPTION 'approval required'; END IF;
 IF EXISTS(SELECT FROM jsonb_object_keys(p_condition) k WHERE NOT EXISTS(SELECT FROM public.order_items i WHERE i.order_id=p_order AND i.product_id::text=k)) THEN RAISE EXCEPTION 'unexpected product'; END IF;
 PERFORM set_config('qor.operation','RETURNED',true);
 FOR it IN SELECT product_id,quantity FROM public.order_items WHERE order_id=p_order ORDER BY product_id LOOP
  broken:=(p_condition->>it.product_id::text)::int;
  IF broken IS NULL OR broken NOT BETWEEN 0 AND it.quantity THEN RAISE EXCEPTION 'invalid inspected quantity'; END IF;
  UPDATE public.products SET stock=stock+it.quantity-broken,damaged=damaged+broken WHERE id=it.product_id;
 END LOOP;
 UPDATE public.orders SET status='RETURNED',updated_at=now() WHERE id=p_order;
 INSERT INTO public.audit_log(action,actor,db_user,old_value,new_value,reason) VALUES('ORDER',who,session_user,s,'RETURNED','#'||p_order);
END $$;
REVOKE ALL ON FUNCTION public.receive_return(bigint,jsonb) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.receive_return(bigint,jsonb) TO qor_warehouse;
CREATE FUNCTION public.record_account_change() RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
DECLARE who text:=coalesce(nullif(current_setting('qor.actor',true),''),session_user);
BEGIN
 IF (old.username,old.password_hash,old.active,old.role,old.auth_version) IS DISTINCT FROM (new.username,new.password_hash,new.active,new.role,new.auth_version) THEN
  INSERT INTO public.notifications(user_id,kind) VALUES(new.id,'SECURITY_CHANGE');
  INSERT INTO public.audit_log(action,actor,db_user,old_value,new_value,reason) VALUES('ACCOUNT',who,session_user,
   jsonb_build_object('login',old.username,'active',old.active,'role',old.role)::text,
   jsonb_build_object('login',new.username,'active',new.active,'role',new.role,'password_changed',old.password_hash<>new.password_hash)::text,
   coalesce(nullif(current_setting('qor.reason',true),''),'#'||new.id));
 END IF; RETURN new;
END $$;
REVOKE ALL ON FUNCTION public.record_account_change() FROM PUBLIC;
CREATE TRIGGER account_history AFTER UPDATE ON public.users FOR EACH ROW EXECUTE FUNCTION public.record_account_change();
CREATE FUNCTION public.record_attributes() RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
DECLARE before jsonb:=to_jsonb(old)-ARRAY['stock','reserved','damaged','price','active','id','created_at']; after jsonb:=to_jsonb(new)-ARRAY['stock','reserved','damaged','price','active','id','created_at']; keys text[];
BEGIN SELECT array_agg(key) INTO keys FROM jsonb_each(before) WHERE value IS DISTINCT FROM after->key;
 IF keys IS NOT NULL THEN INSERT INTO public.audit_log(action,product_id,actor,db_user,old_value,new_value,reason)
 VALUES('ATTRIBUTES',new.id,coalesce(current_setting('qor.actor',true),session_user),session_user,
 (SELECT jsonb_object_agg(key,value) FROM jsonb_each(before) WHERE key=ANY(keys)),
 (SELECT jsonb_object_agg(key,value) FROM jsonb_each(after) WHERE key=ANY(keys)),current_setting('qor.reason',true)); END IF;RETURN new;
END $$;
REVOKE ALL ON FUNCTION public.record_attributes() FROM PUBLIC;
CREATE TRIGGER product_attributes AFTER UPDATE ON public.products FOR EACH ROW EXECUTE FUNCTION public.record_attributes();
COMMIT;
