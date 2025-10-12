// cloud.js - LeanCloud云函数
const AV = require('leanengine');

// 微信小程序配置
const WX_CONFIG = {
  appid: 'wx96e4d46010ba9a1d',
  secret: '469040bbadbdd6fbdb1ab5d3a689cf1b'
};

/**
 * 云函数：微信登录
 */
AV.Cloud.define('wechatLogin', async (request) => {
  const { code } = request.params;

  if (!code) {
    throw new AV.Cloud.Error('缺少code参数');
  }

  try {
    // 1. 调用微信API换取openid（使用 AV.Cloud.httpRequest）
    const url = `https://api.weixin.qq.com/sns/jscode2session?appid=${WX_CONFIG.appid}&secret=${WX_CONFIG.secret}&js_code=${code}&grant_type=authorization_code`;

    const response = await AV.Cloud.httpRequest({
      method: 'GET',
      url: url
    });

    const data = JSON.parse(response.text);
    const { openid, session_key, errcode, errmsg } = data;

    if (errcode) {
      throw new AV.Cloud.Error(`微信登录失败: ${errmsg}`);
    }

    // 2. 查询用户是否存在
    const query = new AV.Query('Users');
    query.equalTo('openid', openid);
    let user = await query.first();

    if (!user) {
      // 3. 新用户，创建记录
      const Users = AV.Object.extend('Users');
      user = new Users();
      user.set('openid', openid);
      user.set('nickname', null);
      user.set('avatar', null);
      user.set('isVip', false);
      user.set('imageCount', 1);
      user.set('videoCount', 1);
      user.set('totalImageGenerated', 0);
      user.set('totalVideoGenerated', 0);
      await user.save();
    } else {
      // 4. 老用户，更新登录时间（自动更新updatedAt）
      await user.save();
    }

    // 5. 返回用户信息
    return {
      success: true,
      openid: openid,
      userId: user.id,
      userInfo: {
        nickname: user.get('nickname'),
        avatar: user.get('avatar'),
        isVip: user.get('isVip'),
        imageCount: user.get('imageCount'),
        videoCount: user.get('videoCount'),
        totalImageGenerated: user.get('totalImageGenerated'),
        totalVideoGenerated: user.get('totalVideoGenerated')
      }
    };

  } catch (error) {
    console.error('wechatLogin error:', error);
    throw new AV.Cloud.Error(error.message);
  }
});

/**
 * 云函数：获取用户信息
 */
AV.Cloud.define('getUserInfo', async (request) => {
  const { userId } = request.params;

  if (!userId) {
    throw new AV.Cloud.Error('缺少userId参数');
  }

  try {
    const query = new AV.Query('Users');
    const user = await query.get(userId);

    if (!user) {
      throw new AV.Cloud.Error('用户不存在');
    }

    return {
      success: true,
      userInfo: {
        nickname: user.get('nickname'),
        avatar: user.get('avatar'),
        isVip: user.get('isVip'),
        imageCount: user.get('imageCount'),
        videoCount: user.get('videoCount'),
        totalImageGenerated: user.get('totalImageGenerated'),
        totalVideoGenerated: user.get('totalVideoGenerated')
      }
    };

  } catch (error) {
    console.error('getUserInfo error:', error);
    throw new AV.Cloud.Error(error.message);
  }
});

/**
 * 云函数：扣除积分
 */
AV.Cloud.define('deductCredits', async (request) => {
  const { userId, type } = request.params;

  if (!userId || !type) {
    throw new AV.Cloud.Error('缺少参数');
  }

  if (type !== 'image' && type !== 'video') {
    throw new AV.Cloud.Error('type参数必须是image或video');
  }

  try {
    const query = new AV.Query('Users');
    const user = await query.get(userId);

    if (!user) {
      throw new AV.Cloud.Error('用户不存在');
    }

    const countField = type === 'image' ? 'imageCount' : 'videoCount';
    const totalField = type === 'image' ? 'totalImageGenerated' : 'totalVideoGenerated';

    const currentCount = user.get(countField);

    if (currentCount <= 0) {
      return {
        success: false,
        error: '积分不足',
        remaining: 0
      };
    }

    // 扣除积分
    user.increment(countField, -1);
    user.increment(totalField, 1);
    await user.save();

    return {
      success: true,
      remaining: user.get(countField),
      message: `${type === 'image' ? '图片' : '视频'}生成次数-1`
    };

  } catch (error) {
    console.error('deductCredits error:', error);
    throw new AV.Cloud.Error(error.message);
  }
});

/**
 * 云函数：分享奖励
 */
AV.Cloud.define('addShareReward', async (request) => {
  const { userId, shareType } = request.params;

  if (!userId || !shareType) {
    throw new AV.Cloud.Error('缺少参数');
  }

  try {
    // 1. 记录分享
    const ShareRecords = AV.Object.extend('ShareRecords');
    const shareRecord = new ShareRecords();

    const userPointer = AV.Object.createWithoutData('Users', userId);
    shareRecord.set('userId', userPointer);
    shareRecord.set('shareType', shareType);
    shareRecord.set('rewardCount', 1);
    await shareRecord.save();

    // 2. 增加积分
    const query = new AV.Query('Users');
    const user = await query.get(userId);

    if (!user) {
      throw new AV.Cloud.Error('用户不存在');
    }

    user.increment('imageCount', 1);
    await user.save();

    return {
      success: true,
      message: '分享成功，获得1次图片生成机会',
      newImageCount: user.get('imageCount')
    };

  } catch (error) {
    console.error('addShareReward error:', error);
    throw new AV.Cloud.Error(error.message);
  }
});

/**
 * 云函数：保存生成记录
 */
AV.Cloud.define('saveGenerationHistory', async (request) => {
  const { userId, type, prompt, style, ratio, resultUrl, isDefault } = request.params;

  if (!userId || !type || !prompt || !resultUrl) {
    throw new AV.Cloud.Error('缺少必要参数');
  }

  try {
    const GenerationHistory = AV.Object.extend('GenerationHistory');
    const history = new GenerationHistory();

    const userPointer = AV.Object.createWithoutData('Users', userId);
    history.set('userId', userPointer);
    history.set('type', type);
    history.set('prompt', prompt);
    history.set('style', style || 'default');
    history.set('ratio', ratio || '1:1');
    history.set('resultUrl', resultUrl);
    history.set('isDefault', isDefault || false);

    await history.save();

    return {
      success: true,
      message: '保存成功'
    };

  } catch (error) {
    console.error('saveGenerationHistory error:', error);
    throw new AV.Cloud.Error(error.message);
  }
});

module.exports = AV.Cloud;
