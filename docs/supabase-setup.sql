-- 포즈부스 Supabase 준비 (프로젝트 wcbhznmwzpmyhvnqozxc)
-- Supabase 대시보드 > SQL Editor에 붙여 넣고 Run. 여러 번 실행해도 괜찮다.

-- 1. 공개 버킷 booth: 다운로드 페이지가 키 없이 사진·영상을 읽는다.
--    파일 하나 최대 20MB, 사진(JPEG)과 영상(MP4)만 받는다.
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('booth', 'booth', true, 20971520, array['image/jpeg', 'video/mp4'])
on conflict (id) do update
  set public = excluded.public,
      file_size_limit = excluded.file_size_limit,
      allowed_mime_types = excluded.allowed_mime_types;

-- 2. 앱(anon 키)은 booth/sessions/ 아래에 올리기만 할 수 있다. 목록 보기·덮어쓰기·지우기는 열지 않는다.
drop policy if exists "posebooth upload" on storage.objects;
create policy "posebooth upload"
on storage.objects for insert to anon
with check (bucket_id = 'booth' and (storage.foldername(name))[1] = 'sessions');
