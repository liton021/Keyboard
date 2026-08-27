/// Static key layouts. We keep these tiny to avoid pulling in a localization
/// package for the v1.
class KeyDefinitions {
  static const List<String> qwertyTop = ['q','w','e','r','t','y','u','i','o','p'];
  static const List<String> qwertyMid = ['a','s','d','f','g','h','j','k','l'];
  static const List<String> qwertyBot = ['z','x','c','v','b','n','m'];

  static const List<String> digits = [
    '1','2','3','4','5','6','7','8','9','0'
  ];
  static const List<String> symbols = [
    '@','#','\$','%','&','*','-','+','(',')'
  ];
  static const List<String> symbols2 = [
    '!','"','\'','/','\\',':',';',',','.','?'
  ];
}

enum KeyboardPage { letters, digits, symbols }
