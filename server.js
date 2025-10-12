const AV = require('leanengine');

AV.init({
  appId: process.env.LEANCLOUD_APP_ID || 'SvrVpkilYDRk6uLptQXI9lLK-gzGzoHsz',
  appKey: process.env.LEANCLOUD_APP_KEY || 'EWyzgMyelwybOQYEWRlRQyWq',
  masterKey: process.env.LEANCLOUD_APP_MASTER_KEY
});

AV.Cloud.useMasterKey();

// 不要在这里 require cloud.js，LeanCloud 会自动加载
// const app = require('./cloud');

const PORT = process.env.LEANCLOUD_APP_PORT || 3000;

const express = require('express');
const app = express();

// 加载云引擎中间件
app.use(AV.express());

// 云函数从 cloud.js 自动加载，也可手动引入
require('./cloud');

app.get('/', (req, res) => {
  res.send('LeanCloud 云引擎运行中');
});

app.listen(PORT, function () {
  console.log(`LeanCloud 云引擎已启动，端口: ${PORT}`);
  console.log('云函数已加载');
});
