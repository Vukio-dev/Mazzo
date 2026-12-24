-- Stops the notifications to the phone where the caller signed in with that value: when signing out, and when Mazzo finds
-- them turned off. The phone does not keep Firebase's id, and each sign-in has a value of its own. A phone restored from a
-- backup has that of another one, but no session to call this with until it signs in and gets its own.
create function public.remove_phone(sign_in text) returns void
language sql security definer set search_path = '' as $$
    delete from public.phones where player = auth.uid() and phones.sign_in = remove_phone.sign_in;
$$;

revoke execute on function public.remove_phone from public, anon, authenticated;
grant execute on function public.remove_phone to authenticated;
