import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};
const reply = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { ...corsHeaders, "Content-Type": "application/json" } });

function describeError(error: unknown): string {
  if (error instanceof Error && error.message) return error.message;
  if (error && typeof error === "object") {
    const value = error as Record<string, unknown>;
    const parts = [value.message, value.details, value.hint, value.code]
      .filter((part): part is string => typeof part === "string" && part.trim().length > 0);
    return parts.join(" | ") || JSON.stringify(error) || String(error);
  }
  return String(error);
}

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  if (req.method !== "POST") return reply({ ok: false, error: "Isticmaal POST." }, 405);
  try {
    const authHeader = req.headers.get("Authorization");
    const bearer = authHeader?.match(/^Bearer\s+(.+)$/i)?.[1]?.trim();
    if (!bearer) return reply({ ok: false, error: "Login ayaa loo baahan yahay." }, 401);
    const url = Deno.env.get("SUPABASE_URL");
    const anon = Deno.env.get("SUPABASE_ANON_KEY");
    const service = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
    if (!url || !anon || !service) return reply({ ok: false, error: "Supabase secrets ayaa maqan. Hubi Default secrets." }, 500);

    // Verify the exact JWT supplied by the caller. A global Authorization header
    // does not create an Auth session when persistSession is false.
    const caller = createClient(url, anon, { auth: { persistSession: false, autoRefreshToken: false } });
    const { data: authData, error: authError } = await caller.auth.getUser(bearer);
    if (authError || !authData.user) return reply({ ok: false, error: "Maamulka lama xaqiijin." }, 401);
    const admin = createClient(url, service, { auth: { persistSession: false, autoRefreshToken: false } });
    const { data: profile, error: profileError } = await admin.from("swd_profiles").select("role, active").eq("user_id", authData.user.id).maybeSingle();
    if (profileError || !profile || profile.active === false || String(profile.role || "").toLowerCase() !== "superadmin")
      return reply({ ok: false, error: "Kaliya Super Admin ayaa hawshan samayn kara." }, 403);

    let body: Record<string, unknown>;
    try { body = await req.json(); } catch { return reply({ ok: false, error: "Xogta la diray sax ma aha." }, 400); }
    const action = String(body.action || "create").toLowerCase();

    // ADMIN: soo bandhig liiska userada; password/email gaar ah lama soo celinayo.
    if (action === "admin_list_users") {
      const { data: profiles, error } = await admin.from("swd_profiles")
        .select("user_id,display_name,role,active,created_at").order("created_at", { ascending: true });
      if (error) throw error;
      const authUsers: any[] = [];
      for (let page = 1; page <= 20; page++) {
        const { data, error: listError } = await admin.auth.admin.listUsers({ page, perPage: 1000 });
        if (listError) throw listError;
        authUsers.push(...(data.users || []));
        if (!data.users || data.users.length < 1000) break;
      }
      const byId = new Map(authUsers.map(u => [u.id, u]));
      return reply({ ok: true, users: (profiles || []).map(p => {
        const u: any = byId.get(p.user_id);
        return { user_id: p.user_id, display_name: p.display_name || (u?.user_metadata?.display_name || "User aan magac lahayn"),
          username: u?.user_metadata?.username || String(u?.email || "").split("@")[0],
          role: p.role, active: p.active, created_at: p.created_at };
      }) });
    }

    // ADMIN: xogta hal user oo keliya; dhammaan akhrisyada waxaa sameeya server-ka ka dib xaqiijinta Super Admin.
    if (action === "admin_get_user_data") {
      const ownerId = String(body.owner_id || "");
      if (!/^[0-9a-f]{8}-[0-9a-f-]{27,}$/i.test(ownerId)) return reply({ ok: false, error: "User-ka la doortay sax ma aha." }, 400);
      const readAll = async (label: string, makeQuery: () => any) => {
        const rows: any[] = [];
        for (let offset = 0; offset < 50000; offset += 1000) {
          const { data, error } = await makeQuery().range(offset, offset + 999);
          if (error) throw new Error(label + ": " + describeError(error));
          rows.push(...(data || []));
          if (!data || data.length < 1000) return rows;
        }
        throw new Error(label + ": Xogta user-ku waxay dhaaftay xadka 50,000 diiwaan. La xiriir maamulka farsamada.");
      };
      const [customers, payments, appointments] = await Promise.all([
        readAll("Macaamiisha", () => admin.from("swd_customers").select("id,owner_id,sqn,zone,customer_data,updated_at").eq("owner_id", ownerId).order("sqn", { ascending: true })),
        readAll("Lacag-bixinta", () => admin.from("swd_payments").select("id,customer_owner_id,customer_sqn,collector_user_id,collector_name,customer_name,zone,amount,payment_date,method,note,cancelled,cancel_reason,created_at").or("collector_user_id.eq." + ownerId + ",customer_owner_id.eq." + ownerId).order("payment_date", { ascending: false })),
        readAll("Ballamaha", () => admin.from("swd_appointments").select("id,owner_id,appointment_data,created_at").eq("owner_id", ownerId).order("created_at", { ascending: false }))
      ]);
      return reply({ ok: true, customers, payments, appointments });
    }

    // ADMIN: sax hal diiwaan macmiil ah, adigoo ilaalinaya xogtiisa kale.
    if (action === "admin_update_customer") {
      const ownerId = String(body.owner_id || ""), sqn = String(body.sqn || "").trim();
      const data = body.customer_data;
      if (!/^[0-9a-f]{8}-[0-9a-f-]{27,}$/i.test(ownerId) || !sqn || !data || typeof data !== "object" || Array.isArray(data))
        return reply({ ok: false, error: "Faahfaahinta sixitaanka macmiilka ma dhammaystirna." }, 400);
      const zone = String(body.zone ?? "");
      const { data: changed, error } = await admin.from("swd_customers").update({
        customer_data: data, zone, updated_at: new Date().toISOString()
      }).eq("owner_id", ownerId).eq("sqn", sqn).select("id,sqn").maybeSingle();
      if (error) throw error;
      if (!changed) return reply({ ok: false, error: "Macmiilkaas lagama helin xogta user-ka la doortay." }, 404);
      return reply({ ok: true, message: "Xogta macmiilka waa la saxay." });
    }

    // ADMIN: sax lacag-bixin jirta; looma oggola in la abuuro ama la kansalo rasiid halkan.
    if (action === "admin_update_payment") {
      const ownerId = String(body.owner_id || ""), paymentId = String(body.payment_id || "");
      const amount = Number(body.amount), date = String(body.payment_date || "");
      if (!/^[0-9a-f]{8}-[0-9a-f-]{27,}$/i.test(ownerId) || !/^[0-9a-f]{8}-[0-9a-f-]{27,}$/i.test(paymentId) ||
          !Number.isFinite(amount) || amount <= 0 || !/^\d{4}-\d{2}-\d{2}$/.test(date))
        return reply({ ok: false, error: "Lacagta ama taariikhda sax ma aha." }, 400);
      const { data: existing, error: readError } = await admin.from("swd_payments").select("id,collector_user_id,customer_owner_id").eq("id", paymentId).maybeSingle();
      if (readError) throw readError;
      if (!existing || (existing.collector_user_id !== ownerId && existing.customer_owner_id !== ownerId))
        return reply({ ok: false, error: "Rasiidkan kuma xirna user-ka la doortay." }, 404);
      const { error } = await admin.from("swd_payments").update({
        amount, payment_date: date, method: String(body.method || "Cash").slice(0, 60),
        note: String(body.note || "").slice(0, 500), zone: String(body.zone || "").slice(0, 120)
      }).eq("id", paymentId);
      if (error) throw error;
      return reply({ ok: true, message: "Lacag-bixinta waa la saxay." });
    }

    // ADMIN: sax ballan user gaar ah.
    if (action === "admin_update_appointment") {
      const ownerId = String(body.owner_id || ""), appointmentId = String(body.appointment_id || "");
      const data = body.appointment_data;
      if (!/^[0-9a-f]{8}-[0-9a-f-]{27,}$/i.test(ownerId) || !/^[0-9a-f]{8}-[0-9a-f-]{27,}$/i.test(appointmentId) ||
          !data || typeof data !== "object" || Array.isArray(data))
        return reply({ ok: false, error: "Faahfaahinta ballanta ma saxna." }, 400);
      const { data: changed, error } = await admin.from("swd_appointments").update({ appointment_data: data, updated_at: new Date().toISOString() })
        .eq("owner_id", ownerId).eq("id", appointmentId).select("id").maybeSingle();
      if (error) throw error;
      if (!changed) return reply({ ok: false, error: "Ballanta lama helin." }, 404);
      return reply({ ok: true, message: "Ballanta waa la saxay." });
    }

    const username = String(body.username || "").trim().toLowerCase();
    const password = String(body.password || "");
    if (!/^[a-z0-9._-]{3,32}$/.test(username))
      return reply({ ok: false, error: "Username-ku ha noqdo 3–32 xaraf: a-z, 0-9, dhibic, _ ama -." }, 400);
    if (password.length < 8) return reply({ ok: false, error: "Password-ku waa inuu ugu yaraan 8 xaraf ahaadaa." }, 400);

    if (action === "update_password") {
      const email = `${username}@swd-login.invalid`;
      let targetUser: any = null;
      for (let page = 1; page <= 20; page++) {
        const { data, error } = await admin.auth.admin.listUsers({ page, perPage: 1000 });
        if (error) throw error;
        targetUser = (data.users || []).find((u: any) => String(u.email || "").toLowerCase() === email) || null;
        if (targetUser || data.users.length < 1000) break;
      }
      if (!targetUser) return reply({ ok: false, error: "Username-kan lama helin: " + username }, 404);
      const { data: targetProfile, error: targetError } = await admin.from("swd_profiles").select("role").eq("user_id", targetUser.id).maybeSingle();
      if (targetError) throw targetError;
      if (!targetProfile) return reply({ ok: false, error: "Profile-ka user-kan lama helin." }, 404);
      if (String(targetProfile.role || "").toLowerCase() === "superadmin") return reply({ ok: false, error: "Password-ka Super Admin lagama beddeli karo qaybtan." }, 403);
      const { error: updateError } = await admin.auth.admin.updateUserById(targetUser.id, { password });
      if (updateError) throw updateError;
      return reply({ ok: true, action: "update_password", username });
    }

    if (action !== "create") return reply({ ok: false, error: "Action-ka lama aqoonsan." }, 400);
    const displayName = String(body.display_name || "").trim();
    if (!displayName) return reply({ ok: false, error: "Magaca qofka waa loo baahan yahay." }, 400);
    const email = `${username}@swd-login.invalid`;
    const { data: created, error: createError } = await admin.auth.admin.createUser({
      email, password, email_confirm: true, user_metadata: { username, display_name: displayName }
    });
    if (createError || !created.user) return reply({ ok: false, error: "Akoonka lama abuuri karin: " + (createError?.message || "Cilad") });
    const { error: insertError } = await admin.from("swd_profiles").upsert({
      user_id: created.user.id, display_name: displayName, role: "user", active: true
    }, { onConflict: "user_id" });
    if (insertError) {
      await admin.auth.admin.deleteUser(created.user.id);
      return reply({ ok: false, error: "Profile lama abuuri karin: " + insertError.message });
    }
    return reply({ ok: true, username, display_name: displayName });
  } catch (error) {
    const message = describeError(error);
    console.error("clever-processor error:", JSON.stringify(error));
    return reply({ ok: false, error: "Cilad gudaha Function-ka ah: " + message }, 500);
  }
});