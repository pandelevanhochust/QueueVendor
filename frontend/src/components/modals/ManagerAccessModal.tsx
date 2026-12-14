'use client';

import { Frame } from '../Frame';
import { useAuth } from '@/context/AuthContext';
import { useQueue } from '@/context/QueueContext';
import { ManagerPasswordForm } from './ManagerPasswordForm';

export function ManagerAccessModal() {
  const q = useQueue();
  const auth = useAuth();
  const setup = !auth.manager.configured;
  return (
    <Frame
      title={setup ? 'Tạo tài khoản quản lý' : 'Đăng nhập quản lý'}
      subtitle={setup ? 'Đặt mật khẩu quản lý lần đầu. Mật khẩu chỉ được lưu dưới dạng mã hóa.' : 'Nhập mật khẩu quản lý để mở các công cụ quản lý.'}
      onClose={q.closeModal}
    >
      <ManagerPasswordForm onDone={q.closeModal} notify={q.toast} />
    </Frame>
  );
}
