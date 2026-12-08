BEGIN;
INSERT INTO public.qor_migrations(version) VALUES(4);
CREATE FUNCTION public.session_user_id() RETURNS bigint LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog AS $$
 SELECT u.id FROM public.user_sessions s JOIN public.users u ON u.id=s.user_id
 WHERE s.id=nullif(current_setting('qor.sid',true),'')::uuid AND NOT s.revoked AND s.version=u.auth_version AND u.active AND s.last_seen>now()-interval '30 minutes'
$$;
REVOKE ALL ON FUNCTION public.session_user_id() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.session_user_id() TO qor_app;
CREATE FUNCTION public.session_role() RETURNS text LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog AS $$
 SELECT role::text FROM public.users WHERE id=public.session_user_id()
$$;
REVOKE ALL ON FUNCTION public.session_role() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.session_role() TO qor_app;
-- Keep shared storefront reads separate from authentication and from private order lines.
CREATE VIEW public.product_sales AS SELECT i.product_id,sum(i.quantity) sold FROM public.order_items i JOIN public.orders o ON o.id=i.order_id WHERE o.status='COMPLETED' GROUP BY i.product_id;
GRANT SELECT ON public.product_sales TO qor_app;
CREATE VIEW public.chat_people AS SELECT u.id,u.username FROM public.users u WHERE u.id=public.session_user_id() OR EXISTS (
 SELECT FROM public.conversations c LEFT JOIN public.messages m ON m.conversation_id=c.id WHERE (c.owner_id=public.session_user_id() OR c.target_role=public.session_role()) AND (c.owner_id=u.id OR m.sender_id=u.id));
GRANT SELECT ON public.chat_people TO qor_app;
CREATE FUNCTION public.track_order(p_code text,p_phone text) RETURNS jsonb LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog AS $$
 SELECT jsonb_build_object('id',o.id,'code',o.code,'status',o.status,'total',o.total,'created_at',o.created_at,'updated_at',o.updated_at,'fulfillment',o.fulfillment,
 'items',coalesce((SELECT jsonb_agg(jsonb_build_object('product_id',product_id,'product_name',product_name,'quantity',quantity,'unit_price',unit_price) ORDER BY id) FROM public.order_items WHERE order_id=o.id),'[]'),
 'history',coalesce((SELECT jsonb_agg(jsonb_build_object('status',status,'created_at',created_at) ORDER BY id) FROM public.order_history WHERE order_id=o.id),'[]'))
 FROM public.orders o JOIN public.customers c ON c.id=o.customer_id WHERE o.code=p_code AND c.phone=p_phone
$$;
REVOKE ALL ON FUNCTION public.track_order(text,text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.track_order(text,text) TO qor_app;
REVOKE ALL ON public.password_reset_requests FROM qor_app;
REVOKE INSERT,UPDATE ON public.user_sessions FROM qor_app;
GRANT UPDATE(revoked) ON public.user_sessions TO qor_app;
GRANT INSERT,UPDATE(last_seen) ON public.user_sessions TO qor_manager;
GRANT UPDATE(last_login) ON public.users TO qor_manager;
-- The backup account can dump protected rows through a read policy. pg_dump uses --enable-row-security.
DO $$
DECLARE t text;
BEGIN
 FOREACH t IN ARRAY ARRAY['users','customers','orders','order_items','order_history','return_requests','customer_state','customer_addresses','guest_merges','conversations','messages','thread_reads','notifications','user_sessions','guest_tickets'] LOOP
  EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY',t);
  EXECUTE format('CREATE POLICY staff_access ON public.%I TO qor_manager,qor_warehouse USING(true) WITH CHECK(true)',t);
  EXECUTE format('CREATE POLICY backup_read ON public.%I FOR SELECT TO qor_backup USING(true)',t);
 END LOOP;
END $$;
CREATE POLICY self_users ON public.users FOR SELECT TO qor_app USING(id=(SELECT public.session_user_id()));
CREATE POLICY create_customer ON public.users FOR INSERT TO qor_app WITH CHECK(role='CUSTOMER' AND active AND auth_version=0 AND deleted_at IS NULL);
CREATE POLICY profile_update ON public.users FOR UPDATE TO qor_app USING(id=(SELECT public.session_user_id())) WITH CHECK(id=(SELECT public.session_user_id()));
CREATE POLICY own_customers ON public.customers TO qor_app USING(user_id=(SELECT public.session_user_id()));
CREATE POLICY own_orders ON public.orders TO qor_app USING(EXISTS(SELECT FROM public.customers c WHERE c.id=customer_id));
CREATE POLICY own_lines ON public.order_items TO qor_app USING(EXISTS(SELECT FROM public.orders o WHERE o.id=order_id));
CREATE POLICY own_history ON public.order_history TO qor_app USING(EXISTS(SELECT FROM public.orders o WHERE o.id=order_id));
CREATE POLICY own_returns ON public.return_requests TO qor_app USING(EXISTS(SELECT FROM public.orders o WHERE o.id=order_id));
DO $$ DECLARE t text; BEGIN
 FOREACH t IN ARRAY ARRAY['customer_state','customer_addresses','guest_merges','thread_reads','notifications','user_sessions'] LOOP
 EXECUTE format('CREATE POLICY own_row ON public.%I TO qor_app USING(user_id=(SELECT public.session_user_id())) WITH CHECK(user_id=(SELECT public.session_user_id()))',t);
 END LOOP;
END $$;
CREATE POLICY read_conversation ON public.conversations FOR SELECT TO qor_app USING(owner_id=(SELECT public.session_user_id()) OR target_role=(SELECT public.session_role()));
CREATE POLICY create_conversation ON public.conversations FOR INSERT TO qor_app WITH CHECK(owner_id=(SELECT public.session_user_id()) AND target_role<>(SELECT public.session_role()));
CREATE POLICY close_conversation ON public.conversations FOR UPDATE TO qor_app USING(owner_id=(SELECT public.session_user_id()) OR target_role=(SELECT public.session_role()));
CREATE POLICY read_message ON public.messages FOR SELECT TO qor_app USING(EXISTS(SELECT FROM public.conversations c WHERE c.id=conversation_id));
CREATE POLICY write_message ON public.messages FOR INSERT TO qor_app WITH CHECK(sender_id=(SELECT public.session_user_id()) AND EXISTS(SELECT FROM public.conversations c WHERE c.id=conversation_id AND NOT c.closed));
CREATE POLICY public_ticket ON public.guest_tickets FOR INSERT TO qor_app WITH CHECK(reply IS NULL);
CREATE FUNCTION public.ticket_reply(p_id uuid) RETURNS TABLE(subject varchar,reply varchar,created_at timestamptz) LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog AS $$
 SELECT g.subject,g.reply,g.created_at FROM public.guest_tickets g WHERE g.id=p_id
$$;
REVOKE ALL ON FUNCTION public.ticket_reply(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.ticket_reply(uuid) TO qor_app;
CREATE FUNCTION public.message_notice() RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
BEGIN INSERT INTO public.notifications(user_id,kind,reference) SELECT u.id,'MESSAGE',c.subject FROM public.conversations c JOIN public.users u ON u.id=c.owner_id OR u.role=c.target_role WHERE c.id=new.conversation_id AND u.id<>new.sender_id AND u.active;RETURN new; END $$;
REVOKE ALL ON FUNCTION public.message_notice() FROM PUBLIC;
CREATE TRIGGER message_notice AFTER INSERT ON public.messages FOR EACH ROW EXECUTE FUNCTION public.message_notice();
REVOKE INSERT ON public.notifications FROM qor_app;
-- Anonymous orders have no owner; identified orders and customer actions require the verified session.
ALTER FUNCTION public.checkout(text,uuid,bigint,jsonb,jsonb) RENAME TO checkout_internal;
REVOKE ALL ON FUNCTION public.checkout_internal(text,uuid,bigint,jsonb,jsonb) FROM qor_app;
CREATE FUNCTION public.checkout(p_scope text,p_key uuid,p_user bigint,p_data jsonb,p_items jsonb) RETURNS TABLE(code text,total bigint) LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
BEGIN IF p_user IS DISTINCT FROM public.session_user_id() THEN RAISE insufficient_privilege; END IF;
 RETURN QUERY SELECT * FROM public.checkout_internal(p_scope,p_key,p_user,p_data,p_items); END $$;
REVOKE ALL ON FUNCTION public.checkout(text,uuid,bigint,jsonb,jsonb) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.checkout(text,uuid,bigint,jsonb,jsonb) TO qor_app;
ALTER FUNCTION public.customer_order_action(bigint,bigint,text,text) RENAME TO customer_action_internal;
REVOKE ALL ON FUNCTION public.customer_action_internal(bigint,bigint,text,text) FROM qor_app;
CREATE FUNCTION public.customer_order_action(p_id bigint,p_user bigint,p_op text,p_reason text) RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
BEGIN IF p_user IS NULL OR p_user IS DISTINCT FROM public.session_user_id() THEN RAISE insufficient_privilege; END IF;
 PERFORM public.customer_action_internal(p_id,p_user,p_op,p_reason); END $$;
REVOKE ALL ON FUNCTION public.customer_order_action(bigint,bigint,text,text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.customer_order_action(bigint,bigint,text,text) TO qor_app;
GRANT SELECT ON public.product_sales,public.chat_people TO qor_backup;
COMMIT;
