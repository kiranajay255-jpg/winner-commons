self.addEventListener("push",event=>{
 event.waitUntil(self.registration.showNotification("Winner · 设备互联",{
  body:"工作区有更新，请登录查看。",tag:"winner48",renotify:true
 }));
});
self.addEventListener("notificationclick",event=>{
 event.notification.close();
 event.waitUntil(self.clients.openWindow("/#connect48"));
});