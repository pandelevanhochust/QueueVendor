'use client';

import { Button, Layout, Menu, Segmented } from 'antd';
import { useAuth } from '@/context/AuthContext';
import { useQueue } from '@/context/QueueContext';
import { GuestPreview } from './GuestPreview';
import { LanguageSwitcher } from './LanguageSwitcher';
import { StaffPanel } from './StaffPanel';

const { Sider, Content } = Layout;

export function AppShell() {
  const auth = useAuth();
  const q = useQueue();
  const who = auth.staff.authenticated ? auth.staff.name : auth.manager.authenticated ? 'Quản lý' : '';
  const initials = (who || 'ML').split(' ').map((x) => x[0]).join('').slice(0, 2).toUpperCase();

  const nav = [
    { key: 'rooms', icon: <span className="nav-ico">▦</span>, label: 'Quản lý phòng' },
    { key: 'staff', icon: <span className="nav-ico">◷</span>, label: 'Nhân viên & ca làm' },
    { key: 'customers', icon: <span className="nav-ico">♧</span>, label: 'Khách hàng' },
    { key: 'reports', icon: <span className="nav-ico">▤</span>, label: 'Báo cáo' },
  ];
  const navToast: Record<string, string> = {
    staff: 'Mục nhân viên và ca làm trong bản demo',
    customers: 'Danh sách khách hàng sẽ có trong bản cập nhật sau',
    reports: 'Mục báo cáo trong bản demo',
  };

  const managerLabel = auth.manager.authenticated ? 'Quản lý ✓' : auth.manager.configured ? 'Đăng nhập quản lý' : 'Thiết lập quản lý';

  return (
    <Layout className="app-shell" hasSider>
      <Sider className="side" width={240} collapsedWidth={58} breakpoint="lg" trigger={null} theme="light">
        <div className="brand">
          <div className="brandmark">❋</div>
          <div>
            <b>Favori Foto</b>
            <small>Không gian chụp ảnh & trà</small>
          </div>
        </div>
        <div className="navlabel">Không gian làm việc</div>
        <Menu
          mode="inline"
          selectedKeys={['rooms']}
          items={nav}
          onClick={({ key }) => navToast[key] && q.toast(navToast[key])}
        />
        <div className="sidebottom">
          <div className="avatar">{initials}</div>
          <div>
            <b>{who || 'Mia Lê'}</b>
            <small>Nhân viên phục vụ · đang trong ca</small>
          </div>
        </div>
      </Sider>
      <Layout style={{ background: 'transparent' }}>
        <Content className="main">
          <div className="top">
            <div className="crumb">Favori Foto　/　<b>{q.view === 'staff' ? 'Quản lý phòng' : 'Giao diện khách'}</b></div>
            <div className="topright">
              <div className="live"><i />{q.checkedIn.length} nhân viên đang làm</div>
              <LanguageSwitcher />
              <Segmented
                value={q.view}
                onChange={(v) => q.setView(v as 'staff' | 'guest')}
                options={[
                  { label: 'Giao diện nhân viên', value: 'staff' },
                  { label: 'Xem trước giao diện khách', value: 'guest' },
                ]}
              />
              {auth.staff.authenticated && (
                <Button size="small" onClick={() => void auth.staffLogout()}>Đăng xuất nhân viên</Button>
              )}
              <Button
                size="small"
                onClick={() =>
                  auth.manager.authenticated ? q.toast('Bạn đang đăng nhập với quyền quản lý') : q.openModal({ type: 'managerAccess' })
                }
              >
                {managerLabel}
              </Button>
              {auth.manager.authenticated && (
                <div className="manager-tools">
                  <Button size="small" onClick={() => q.openModal({ type: 'managerStaff' })}>Tài khoản nhân viên</Button>
                  <Button size="small" onClick={() => q.openModal({ type: 'managerRooms' })}>Sửa phòng</Button>
                  <Button size="small" onClick={() => q.openModal({ type: 'managerStorage' })}>Kho dữ liệu</Button>
                  <Button
                    size="small"
                    onClick={async () => {
                      await auth.managerLogout();
                      q.toast('Đã đăng xuất quản lý');
                    }}
                  >
                    Đăng xuất
                  </Button>
                </div>
              )}
            </div>
          </div>
          {q.view === 'staff' ? <StaffPanel /> : <GuestPreview />}
        </Content>
      </Layout>
    </Layout>
  );
}
